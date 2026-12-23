//! Song recognition: listens to what is playing for a few seconds and asks Shazam.

use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use serde_json::{json, Value};
use tracing::info;

use crate::engine::pcm::PcmQueue;
use crate::shazam::{self, ShazamError};

static IDENTIFYING_NOW: AtomicBool = AtomicBool::new(false);
static CANCEL: AtomicBool = AtomicBool::new(false);

const CAPTURE_SECS: u64 = 7;
const MAX_ATTEMPTS: u32 = 3;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Phase {
    Recording,
    Retrying,
    Encoding,
    Sending,
}

#[derive(Debug, Clone)]
pub enum Outcome {
    /// The song, in the history format (artist, title, album, release_date, cover, song_link, is_shazam).
    Found(Value),
    NoMatch,
    AlreadyRunning,
    /// Nothing was heard (not playing).
    NoAudio,
    Failed(String),
    Cancelled,
}

struct Guard<'a>(&'a PcmQueue);

impl Drop for Guard<'_> {
    fn drop(&mut self) {
        self.0.finish_capture();
        IDENTIFYING_NOW.store(false, Ordering::Release);
    }
}

/// Stops a running identification at its next step.
pub fn cancel() {
    if is_running() {
        CANCEL.store(true, Ordering::Release);
    }
}

pub fn is_running() -> bool {
    IDENTIFYING_NOW.load(Ordering::Acquire)
}

pub async fn identify(queue: &PcmQueue, phase: impl Fn(Phase)) -> Outcome {
    if IDENTIFYING_NOW
        .compare_exchange(false, true, Ordering::Acquire, Ordering::Relaxed)
        .is_err()
    {
        return Outcome::AlreadyRunning;
    }
    CANCEL.store(false, Ordering::Release);
    let _guard = Guard(queue);
    let mut last_error = None;

    for attempt in 1..=MAX_ATTEMPTS {
        phase(if attempt == 1 { Phase::Recording } else { Phase::Retrying });
        queue.start_capture();
        for _ in 0..CAPTURE_SECS * 10 {
            tokio::time::sleep(Duration::from_millis(100)).await;
            if CANCEL.load(Ordering::Acquire) {
                return Outcome::Cancelled;
            }
        }
        let (samples, rate) = queue.finish_capture();
        // Less than two seconds heard: not enough to match.
        if samples.len() < (rate as usize) * 2 {
            if attempt == MAX_ATTEMPTS {
                return Outcome::NoAudio;
            }
            continue;
        }
        info!("Recognition: {} samples at {} Hz (attempt {})", samples.len(), rate, attempt);
        phase(Phase::Encoding);
        let pcm = shazam::to_16k_i16(&samples, rate);
        phase(Phase::Sending);
        let result = shazam::recognize(&pcm).await;
        if CANCEL.load(Ordering::Acquire) {
            return Outcome::Cancelled;
        }
        match result {
            Ok(found) => {
                return Outcome::Found(json!({
                    "artist": found.artist,
                    "title": found.title,
                    "album": found.album,
                    "release_date": found.release_date,
                    "cover": found.cover,
                    "song_link": found.song_link,
                    "is_shazam": true,
                }));
            }
            Err(ShazamError::NoMatch) => {
                info!("Recognition attempt {} found no match", attempt);
                last_error = None;
            }
            Err(ShazamError::Request(error)) => {
                info!("Recognition attempt {} failed: {}", attempt, error);
                last_error = Some(error);
            }
        }
    }
    match last_error {
        Some(error) => Outcome::Failed(error),
        None => Outcome::NoMatch,
    }
}
