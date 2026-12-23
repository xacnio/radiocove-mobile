//! Decoded audio waiting for the platform's audio output, which pulls it.
//! Equalizer, volume, level meter and recognition capture work on pulled audio, so they follow what is heard.

use std::collections::VecDeque;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Condvar, Mutex};
use std::time::{Duration, Instant};

use super::eq::Equalizer;

const MAX_QUEUED_SECS: f64 = 2.5;
/// Audio buffered before output starts, and again after running dry.
const PRIME_SECS: f64 = 0.4;
const LEVEL_SAMPLES: usize = 512;
const MAX_CAPTURE_SECS: u32 = 12;

struct Chunk {
    rate: u32,
    channels: u16,
    samples: Vec<f32>,
    pos: usize,
}

impl Chunk {
    fn secs(&self) -> f64 {
        (self.samples.len() - self.pos) as f64 / (self.channels.max(1) as f64 * self.rate.max(1) as f64)
    }
}

struct State {
    generation: u64,
    chunks: VecDeque<Chunk>,
    queued_secs: f64,
    flush: bool,
    primed: bool,
    level_buffer: Vec<f32>,
    level_smoothed: f32,
    capture: Option<Capture>,
    equalizer: Option<Equalizer>,
}

struct Capture {
    rate: u32,
    samples: Vec<f32>,
}

/// One pull: interleaved f32 samples.
pub struct PcmOut {
    pub rate: u32,
    pub channels: u16,
    pub samples: Vec<f32>,
    /// The output should drop what it has buffered (new station, skipped ad).
    pub flush: bool,
}

pub struct PcmQueue {
    state: Mutex<State>,
    readable: Condvar,
    writable: Condvar,
    volume: AtomicU32,
    level: AtomicU32,
    capturing: AtomicBool,
}

impl Default for PcmQueue {
    fn default() -> Self {
        Self::new()
    }
}

impl PcmQueue {
    pub fn new() -> Self {
        Self {
            state: Mutex::new(State {
                generation: 0,
                chunks: VecDeque::new(),
                queued_secs: 0.0,
                flush: false,
                primed: false,
                level_buffer: Vec::with_capacity(LEVEL_SAMPLES),
                level_smoothed: 0.0,
                capture: None,
                equalizer: None,
            }),
            readable: Condvar::new(),
            writable: Condvar::new(),
            volume: AtomicU32::new(1.0f32.to_bits()),
            level: AtomicU32::new(0),
            capturing: AtomicBool::new(false),
        }
    }

    /// Starts a new session: drops queued audio and returns the session's generation.
    pub fn reset(&self) -> u64 {
        let mut state = self.state.lock().unwrap();
        state.generation += 1;
        state.chunks.clear();
        state.queued_secs = 0.0;
        state.flush = true;
        state.primed = false;
        state.level_smoothed = 0.0;
        state.equalizer = None;
        self.level.store(0, Ordering::Relaxed);
        self.writable.notify_all();
        self.readable.notify_all();
        state.generation
    }

    /// Drops queued audio of this session (an ad was skipped).
    pub fn flush(&self, generation: u64) {
        let mut state = self.state.lock().unwrap();
        if state.generation == generation {
            state.chunks.clear();
            state.queued_secs = 0.0;
            state.flush = true;
            state.primed = false;
            self.writable.notify_all();
        }
    }

    /// Blocks while the queue is full. False when the session is over.
    pub fn push(
        &self,
        generation: u64,
        rate: u32,
        channels: u16,
        samples: Vec<f32>,
        shutdown: &AtomicBool,
    ) -> bool {
        let mut state = self.state.lock().unwrap();
        loop {
            if state.generation != generation || shutdown.load(Ordering::Relaxed) {
                return false;
            }
            if state.queued_secs < MAX_QUEUED_SECS {
                break;
            }
            state = self
                .writable
                .wait_timeout(state, Duration::from_millis(100))
                .unwrap()
                .0;
        }
        let chunk = Chunk { rate, channels: channels.max(1), samples, pos: 0 };
        state.queued_secs += chunk.secs();
        state.chunks.push_back(chunk);
        if !state.primed && state.queued_secs >= PRIME_SECS {
            state.primed = true;
        }
        self.readable.notify_all();
        true
    }

    /// Up to `max_frames` frames of one format, waiting up to `timeout` for audio.
    /// `None` when nothing is ready (the output should play silence or wait).
    pub fn pull(&self, max_frames: usize, timeout: Duration) -> Option<PcmOut> {
        let deadline = Instant::now() + timeout;
        let mut state = self.state.lock().unwrap();
        loop {
            if state.primed && !state.chunks.is_empty() {
                break;
            }
            let now = Instant::now();
            if now >= deadline {
                // A pending flush still has to reach the output.
                if std::mem::take(&mut state.flush) {
                    return Some(PcmOut { rate: 0, channels: 0, samples: Vec::new(), flush: true });
                }
                return None;
            }
            state = self.readable.wait_timeout(state, deadline - now).unwrap().0;
        }

        let flush = std::mem::take(&mut state.flush);
        let max_frames = max_frames.max(1);
        let (rate, channels) = {
            let front = state.chunks.front().unwrap();
            (front.rate, front.channels)
        };
        let want = max_frames * channels as usize;
        let mut samples = Vec::with_capacity(want);
        while samples.len() < want {
            let Some(front) = state.chunks.front_mut() else { break };
            if front.rate != rate || front.channels != channels {
                break;
            }
            let take = (want - samples.len()).min(front.samples.len() - front.pos);
            samples.extend_from_slice(&front.samples[front.pos..front.pos + take]);
            front.pos += take;
            if front.pos >= front.samples.len() {
                state.chunks.pop_front();
            }
        }
        let secs = samples.len() as f64 / (channels as f64 * rate as f64);
        state.queued_secs = (state.queued_secs - secs).max(0.0);
        if state.chunks.is_empty() {
            // Ran dry: buffer again before playing on.
            state.primed = false;
            state.queued_secs = 0.0;
        }
        self.writable.notify_all();

        if !state.equalizer.as_ref().is_some_and(|eq| eq.matches(rate, channels)) {
            state.equalizer = Some(Equalizer::new(rate, channels));
        }
        if let Some(eq) = state.equalizer.as_mut() {
            eq.process(&mut samples);
        }
        self.meter(&mut state, &samples, channels, rate);
        let volume = f32::from_bits(self.volume.load(Ordering::Relaxed));
        if (volume - 1.0).abs() > f32::EPSILON {
            for sample in &mut samples {
                *sample *= volume;
            }
        }
        Some(PcmOut { rate, channels, samples, flush })
    }

    fn meter(&self, state: &mut State, samples: &[f32], channels: u16, rate: u32) {
        let ch = channels.max(1) as usize;
        let capturing = self.capturing.load(Ordering::Relaxed);
        if capturing {
            let capture = state.capture.get_or_insert_with(|| Capture { rate, samples: Vec::new() });
            if capture.rate != rate {
                capture.rate = rate;
                capture.samples.clear();
            }
            let max = (rate * MAX_CAPTURE_SECS) as usize;
            for frame in samples.chunks(ch) {
                if capture.samples.len() >= max {
                    break;
                }
                capture.samples.push(frame.iter().sum::<f32>() / ch as f32);
            }
        }
        for frame in samples.chunks(ch) {
            let mono = frame.iter().sum::<f32>() / ch as f32;
            state.level_buffer.push(mono);
            if state.level_buffer.len() >= LEVEL_SAMPLES {
                let sum_sq: f32 = state.level_buffer.iter().map(|s| s * s).sum();
                let rms = (sum_sq / state.level_buffer.len() as f32).sqrt();
                let db = if rms > 1e-6 { (20.0 * rms.log10()).max(-48.0) } else { -48.0 };
                let level = ((db + 48.0) / 48.0).clamp(0.0, 1.0);
                state.level_smoothed = if level > state.level_smoothed {
                    state.level_smoothed * 0.2 + level * 0.8
                } else {
                    state.level_smoothed * 0.85 + level * 0.15
                };
                self.level.store(state.level_smoothed.to_bits(), Ordering::Relaxed);
                state.level_buffer.clear();
            }
        }
    }

    pub fn set_volume(&self, volume: f32) {
        self.volume.store(volume.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed);
    }

    pub fn volume(&self) -> f32 {
        f32::from_bits(self.volume.load(Ordering::Relaxed))
    }

    /// 0..1, smoothed RMS of what was last pulled.
    pub fn level(&self) -> f32 {
        f32::from_bits(self.level.load(Ordering::Relaxed))
    }

    pub fn clear_level(&self) {
        self.level.store(0, Ordering::Relaxed);
    }

    pub fn start_capture(&self) {
        self.state.lock().unwrap().capture = None;
        self.capturing.store(true, Ordering::Relaxed);
    }

    /// Mono samples and their rate.
    pub fn finish_capture(&self) -> (Vec<f32>, u32) {
        self.capturing.store(false, Ordering::Relaxed);
        match self.state.lock().unwrap().capture.take() {
            Some(capture) => (capture.samples, capture.rate),
            None => (Vec::new(), 44100),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pulls_after_priming_and_drops_stale_sessions() {
        let queue = PcmQueue::new();
        let shutdown = AtomicBool::new(false);
        let generation = queue.reset();
        assert!(queue.push(generation, 1000, 1, vec![0.5; 100], &shutdown));
        // 0.1 s is below the priming threshold.
        assert!(queue.pull(50, Duration::from_millis(1)).map_or(true, |out| out.samples.is_empty()));
        assert!(queue.push(generation, 1000, 1, vec![0.5; 400], &shutdown));
        let out = queue.pull(50, Duration::from_millis(1)).unwrap();
        assert_eq!(out.samples.len(), 50);
        assert_eq!(out.rate, 1000);

        let next = queue.reset();
        assert!(!queue.push(generation, 1000, 1, vec![0.0; 10], &shutdown));
        assert!(queue.push(next, 1000, 1, vec![0.0; 10], &shutdown));
    }
}
