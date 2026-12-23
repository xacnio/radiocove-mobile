//! Decodes the stream into PCM: manual ADTS parsing for AAC, symphonia probe for the rest.

use std::io::{self, Read, Seek, SeekFrom};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex};
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{CodecParameters, DecoderOptions, CODEC_TYPE_AAC};
use symphonia::core::formats::Packet;
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use tracing::{debug, error, info, warn};

use super::events::{self, PlaybackContext};
use super::pcm::PcmQueue;
use super::types::{PlaybackStatus, PlayerMessage};

/// ISO 14496-3 sample rate table.
const SAMPLE_RATES: [u32; 13] = [
    96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350,
];

pub struct DecodeTarget {
    pub queue: Arc<PcmQueue>,
    pub generation: u64,
    pub shutdown: Arc<AtomicBool>,
    pub context: PlaybackContext,
}

impl DecodeTarget {
    fn stopped(&self) -> bool {
        self.shutdown.load(Ordering::Relaxed)
    }

    /// False once this session is over.
    fn push(&self, rate: u32, channels: u16, samples: Vec<f32>) -> bool {
        self.queue
            .push(self.generation, rate, channels, samples, &self.shutdown)
    }
}

pub fn run_decode_loop(audio_rx: Receiver<PlayerMessage>, target: DecodeTarget) {
    let mut reader = ChannelReader::new(audio_rx, Arc::clone(&target.shutdown));

    let mut peek = vec![0u8; 16384];
    let mut n = 0;
    while n < 16384 {
        if target.stopped() {
            break;
        }
        match reader.read(&mut peek[n..]) {
            Ok(0) => break,
            Ok(count) => n += count,
            Err(_) => break,
        }
        // 8 KB holds well over the three ADTS frames needed for detection.
        if n >= 8192 {
            break;
        }
    }

    if n < 2 {
        if !target.stopped() {
            error!("Failed to read initial stream bytes");
            events::emit_error(&target.context, "No data from stream");
        }
        return;
    }
    peek.truncate(n);

    // Symphonia's probe mistakes ADTS for MP3, so AAC gets its own decoder.
    if let Some(offset) = find_adts_sync(&peek) {
        if offset > 0 {
            peek = peek[offset..].to_vec();
        }
        info!("Routing stream via manual ADTS decode");
        run_adts_decode(PrefixedReader::new(peek, reader), &target);
    } else {
        info!("Routing stream via symphonia probe");
        run_probe_decode(PrefixedReader::new(peek, reader), Hint::new(), &target);
    }
    info!("Decode thread exiting");
}

/// Offset of the first ADTS sync followed by two more, to reject MP3 false positives.
fn find_adts_sync(buf: &[u8]) -> Option<usize> {
    if buf.len() < 7 {
        return None;
    }
    let frame_len = |i: usize| {
        ((buf[i + 3] as usize & 0x03) << 11) | ((buf[i + 4] as usize) << 3) | ((buf[i + 5] as usize) >> 5)
    };
    let is_sync = |i: usize| buf[i] == 0xFF && (buf[i + 1] & 0xF6) == 0xF0;
    for i in 0..buf.len().saturating_sub(7) {
        if !is_sync(i) {
            continue;
        }
        let len = frame_len(i);
        if !(7..=8192).contains(&len) {
            continue;
        }
        let next = i + len;
        if next + 6 < buf.len() && is_sync(next) {
            let next_next = next + frame_len(next);
            if next_next + 1 < buf.len() && is_sync(next_next) {
                return Some(i);
            }
        }
    }
    None
}

fn run_adts_decode(mut reader: PrefixedReader, target: &DecodeTarget) {
    let mut decoder: Option<Box<dyn symphonia::core::codecs::Decoder>> = None;
    let mut packet_ts: u64 = 0;

    events::emit_status(&target.context, PlaybackStatus::Playing);

    loop {
        if target.stopped() {
            break;
        }
        if reader.flush_requested() {
            info!("ADTS: flushing buffered ads");
            target.queue.flush(target.generation);
        }

        let mut sync = [0u8; 2];
        if reader.read_exact(&mut sync).is_err() {
            break;
        }
        let mut resync_count = 0usize;
        while !(sync[0] == 0xFF && (sync[1] & 0xF6) == 0xF0) {
            sync[0] = sync[1];
            if reader.read_exact(&mut sync[1..2]).is_err() {
                return;
            }
            resync_count += 1;
            if resync_count > 65536 {
                warn!("ADTS: no sync after 64KB, giving up");
                events::emit_error(&target.context, "ADTS stream lost sync");
                return;
            }
        }

        let mut rest = [0u8; 5];
        if reader.read_exact(&mut rest).is_err() {
            break;
        }
        let header = [sync[0], sync[1], rest[0], rest[1], rest[2], rest[3], rest[4]];

        let protection_absent = (header[1] & 0x01) != 0;
        let profile = ((header[2] >> 6) & 0x03) + 1;
        let sample_rate_idx = ((header[2] >> 2) & 0x0F) as usize;
        let channel_config = ((header[2] & 0x01) << 2) | ((header[3] >> 6) & 0x03);
        let frame_length = (((header[3] & 0x03) as usize) << 11)
            | ((header[4] as usize) << 3)
            | ((header[5] >> 5) as usize);
        let header_size: usize = if protection_absent { 7 } else { 9 };
        if frame_length < header_size || frame_length > 8192 {
            continue;
        }
        if !protection_absent {
            let mut crc = [0u8; 2];
            if reader.read_exact(&mut crc).is_err() {
                break;
            }
        }
        let mut payload = vec![0u8; frame_length - header_size];
        if reader.read_exact(&mut payload).is_err() {
            break;
        }

        if decoder.is_none() {
            let sample_rate = SAMPLE_RATES.get(sample_rate_idx).copied().unwrap_or(44100);
            let sri = sample_rate_idx as u8;
            let asc: [u8; 2] = [
                (profile << 3) | (sri >> 1),
                ((sri & 1) << 7) | (channel_config << 3),
            ];
            let mut params = CodecParameters::new();
            params.for_codec(CODEC_TYPE_AAC).with_sample_rate(sample_rate);
            params.extra_data = Some(Box::from(asc));
            match symphonia::default::get_codecs().make(&params, &DecoderOptions::default()) {
                Ok(d) => decoder = Some(d),
                Err(e) => {
                    error!("AAC codec creation failed: {}", e);
                    events::emit_error(&target.context, &format!("AAC codec failed: {}", e));
                    return;
                }
            }
        }

        let dec = decoder.as_mut().unwrap();
        let packet = Packet::new_from_boxed_slice(0, packet_ts, 1024, payload.into_boxed_slice());
        packet_ts += 1024;

        match dec.decode(&packet) {
            Ok(decoded) => {
                let spec = *decoded.spec();
                let mut sb = SampleBuffer::<f32>::new(decoded.capacity() as u64, spec);
                sb.copy_interleaved_ref(decoded);
                let samples = sb.samples().to_vec();
                if samples.is_empty() {
                    continue;
                }
                let ch = spec.channels.count() as u16;
                let rate = spec.rate;
                if !target.push(rate, ch, samples) {
                    break;
                }
            }
            Err(symphonia::core::errors::Error::DecodeError(msg)) => {
                debug!("ADTS frame decode skip: {}", msg);
            }
            Err(e) => {
                warn!("ADTS fatal decode error: {}", e);
                break;
            }
        }
    }
}

fn run_probe_decode(reader: PrefixedReader, hint: Hint, target: &DecodeTarget) {
    let flush = Arc::clone(&reader.inner.flush_requested);
    let mss = MediaSourceStream::new(Box::new(reader), Default::default());

    let probe_result = match symphonia::default::get_probe().format(
        &hint,
        mss,
        &symphonia::core::formats::FormatOptions::default(),
        &MetadataOptions::default(),
    ) {
        Ok(r) => r,
        Err(e) => {
            if !target.stopped() {
                error!("Format probe failed: {}", e);
                events::emit_error(&target.context, &format!("Format probe failed: {}", e));
            }
            return;
        }
    };

    let mut format = probe_result.format;
    let Some(track) = format.default_track().cloned() else {
        events::emit_error(&target.context, "No audio track found");
        return;
    };
    let track_id = track.id;

    let mut decoder = match symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
    {
        Ok(d) => d,
        Err(e) => {
            events::emit_error(&target.context, &format!("Codec failed: {}", e));
            return;
        }
    };

    events::emit_status(&target.context, PlaybackStatus::Playing);

    loop {
        if target.stopped() {
            break;
        }
        if flush.swap(false, Ordering::Relaxed) {
            target.queue.flush(target.generation);
        }
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(symphonia::core::errors::Error::IoError(ref e))
                if e.kind() == io::ErrorKind::UnexpectedEof =>
            {
                break;
            }
            Err(symphonia::core::errors::Error::ResetRequired) => {
                // Chained Ogg streams start a new logical stream per song.
                decoder.reset();
                continue;
            }
            Err(e) => {
                warn!("Packet error: {}", e);
                if target.stopped() {
                    break;
                }
                continue;
            }
        };
        if packet.track_id() != track_id {
            continue;
        }
        match decoder.decode(&packet) {
            Ok(decoded) => {
                let spec = *decoded.spec();
                let mut sb = SampleBuffer::<f32>::new(decoded.capacity() as u64, spec);
                sb.copy_interleaved_ref(decoded);
                let samples = sb.samples().to_vec();
                if samples.is_empty() {
                    continue;
                }
                let ch = spec.channels.count() as u16;
                if !target.push(spec.rate, ch, samples) {
                    break;
                }
            }
            Err(symphonia::core::errors::Error::DecodeError(msg)) => {
                debug!("Decode skip: {}", msg);
            }
            Err(e) => {
                warn!("Fatal decode error: {}", e);
                break;
            }
        }
    }
}

struct ChannelReader {
    rx: Mutex<Receiver<PlayerMessage>>,
    buffer: Vec<u8>,
    pos: usize,
    shutdown: Arc<AtomicBool>,
    flush_requested: Arc<AtomicBool>,
}

impl ChannelReader {
    fn new(rx: Receiver<PlayerMessage>, shutdown: Arc<AtomicBool>) -> Self {
        Self {
            rx: Mutex::new(rx),
            buffer: Vec::new(),
            pos: 0,
            shutdown,
            flush_requested: Arc::new(AtomicBool::new(false)),
        }
    }
}

impl Read for ChannelReader {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if self.pos < self.buffer.len() {
            let n = std::cmp::min(buf.len(), self.buffer.len() - self.pos);
            buf[..n].copy_from_slice(&self.buffer[self.pos..self.pos + n]);
            self.pos += n;
            return Ok(n);
        }
        loop {
            if self.shutdown.load(Ordering::Relaxed) {
                return Ok(0);
            }
            let rx = self.rx.lock().unwrap();
            match rx.recv_timeout(std::time::Duration::from_millis(250)) {
                Ok(PlayerMessage::Audio(bytes)) => {
                    drop(rx);
                    self.buffer = bytes.to_vec();
                    let n = std::cmp::min(buf.len(), self.buffer.len());
                    buf[..n].copy_from_slice(&self.buffer[..n]);
                    self.pos = n;
                    return Ok(n);
                }
                Ok(PlayerMessage::Flush) => {
                    self.flush_requested.store(true, Ordering::Relaxed);
                }
                Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {}
                Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => return Ok(0),
            }
        }
    }
}

/// Replays the peeked bytes before reading on.
struct PrefixedReader {
    prefix: Vec<u8>,
    prefix_pos: usize,
    inner: ChannelReader,
}

impl PrefixedReader {
    fn new(prefix: Vec<u8>, inner: ChannelReader) -> Self {
        Self { prefix, prefix_pos: 0, inner }
    }

    fn flush_requested(&mut self) -> bool {
        self.inner.flush_requested.swap(false, Ordering::Relaxed)
    }
}

impl Read for PrefixedReader {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if self.prefix_pos < self.prefix.len() {
            let n = std::cmp::min(buf.len(), self.prefix.len() - self.prefix_pos);
            buf[..n].copy_from_slice(&self.prefix[self.prefix_pos..self.prefix_pos + n]);
            self.prefix_pos += n;
            Ok(n)
        } else {
            self.inner.read(buf)
        }
    }
}

impl Seek for PrefixedReader {
    fn seek(&mut self, _: SeekFrom) -> io::Result<u64> {
        Err(io::Error::new(io::ErrorKind::Unsupported, "not seekable"))
    }
}

impl MediaSource for PrefixedReader {
    fn is_seekable(&self) -> bool {
        false
    }
    fn byte_len(&self) -> Option<u64> {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn adts_needs_three_frames() {
        // Three 7-byte frames with no payload, MPEG-4 AAC LC 44.1 kHz stereo.
        let frame = [0xFFu8, 0xF1, 0x50, 0x80, 0x00, 0xFF, 0xFC];
        let mut buf = vec![0u8; 3];
        for _ in 0..4 {
            buf.extend_from_slice(&frame);
        }
        assert_eq!(find_adts_sync(&buf), Some(3));
        assert_eq!(find_adts_sync(&buf[..10]), None);
    }
}
