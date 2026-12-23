//! Playback: stream (ICY or HLS) → decode → equalizer → [`PcmQueue`] → the platform's output.

pub mod decoder;
pub mod eq;
pub mod events;
pub mod pcm;
pub mod resample;
pub mod stream;
pub mod types;

use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::Duration;

use tokio::task::JoinHandle;
use tracing::{error, info, warn};

use crate::runtime;
use events::{PlaybackContext, PlaybackEvent};
use pcm::PcmQueue;
use types::{PlaybackStatus, PlayerMessage};

const CHANNEL_BOUND: usize = 8;
const MAX_RETRIES: u32 = 10;
const MAX_BACKOFF_SECS: u64 = 30;

struct Session {
    shutdown: Arc<AtomicBool>,
    live: Arc<AtomicBool>,
    task: JoinHandle<()>,
}

impl Session {
    fn end(self) {
        self.live.store(false, Ordering::Relaxed);
        self.shutdown.store(true, Ordering::Relaxed);
        self.task.abort();
    }
}

pub struct Engine {
    queue: Arc<PcmQueue>,
    session: Mutex<Option<Session>>,
    hls_cache: Arc<Mutex<HashMap<String, String>>>,
    skip_ads: AtomicBool,
    on_event: Arc<dyn Fn(PlaybackEvent) + Send + Sync>,
}

impl Engine {
    pub fn new(on_event: Arc<dyn Fn(PlaybackEvent) + Send + Sync>) -> Self {
        Self {
            queue: Arc::new(PcmQueue::new()),
            session: Mutex::new(None),
            hls_cache: Arc::default(),
            skip_ads: AtomicBool::new(true),
            on_event,
        }
    }

    pub fn queue(&self) -> &Arc<PcmQueue> {
        &self.queue
    }

    pub fn set_skip_ads(&self, skip: bool) {
        self.skip_ads.store(skip, Ordering::Relaxed);
    }

    pub fn is_active(&self) -> bool {
        self.session.lock().unwrap().is_some()
    }

    /// Replaces whatever is playing.
    pub fn play(&self, url: &str) {
        let mut session = self.session.lock().unwrap();
        if let Some(old) = session.take() {
            old.end();
        }
        let generation = self.queue.reset();
        let shutdown = Arc::new(AtomicBool::new(false));
        let live = Arc::new(AtomicBool::new(true));
        let context = PlaybackContext {
            hls_session_cache: Arc::clone(&self.hls_cache),
            on_event: Arc::clone(&self.on_event),
            live: Arc::clone(&live),
        };
        events::emit_status(&context, PlaybackStatus::Connecting);

        let (audio_tx, audio_rx) = mpsc::sync_channel::<PlayerMessage>(CHANNEL_BOUND);
        let target = decoder::DecodeTarget {
            queue: Arc::clone(&self.queue),
            generation,
            shutdown: Arc::clone(&shutdown),
            context: context.clone(),
        };
        let spawned = std::thread::Builder::new()
            .name("radiocove-decode".into())
            .spawn(move || decoder::run_decode_loop(audio_rx, target));
        if let Err(e) = spawned {
            events::emit_error(&context, &format!("Thread spawn failed: {e}"));
            events::emit_status(&context, PlaybackStatus::Stopped);
            return;
        }

        let url = url.to_string();
        let skip_ads = self.skip_ads.load(Ordering::Relaxed);
        let task_shutdown = Arc::clone(&shutdown);
        let task = runtime::get().spawn(async move {
            let play_url = resolve_playlist(&url).await.unwrap_or_else(|| url.clone());
            run_stream_with_reconnect(play_url, url, audio_tx, task_shutdown, context, skip_ads).await;
        });
        *session = Some(Session { shutdown, live, task });
    }

    pub fn stop(&self) {
        if let Some(old) = self.session.lock().unwrap().take() {
            old.end();
        }
        self.queue.reset();
        self.queue.clear_level();
    }
}

/// .pls and .m3u links point at the stream; .m3u8 is HLS and handled by the stream.
async fn resolve_playlist(url: &str) -> Option<String> {
    let lower = url.to_lowercase();
    let path = lower.split(['?', '#']).next().unwrap_or_default();
    let is_pls = path.ends_with(".pls");
    let is_m3u = path.ends_with(".m3u");
    if !is_pls && !is_m3u {
        return None;
    }
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(10))
        .user_agent("Radiocove/1.0")
        .build()
        .ok()?;
    let body = client.get(url).send().await.ok()?.text().await.ok()?;
    let found = body.lines().map(str::trim).find_map(|line| {
        let value = if is_pls {
            line.split_once('=')
                .filter(|(key, _)| key.to_lowercase().starts_with("file"))
                .map(|(_, value)| value.trim())?
        } else {
            line
        };
        (value.starts_with("http://") || value.starts_with("https://")).then(|| value.to_string())
    });
    if let Some(found) = &found {
        info!("Playlist {} resolves to {}", url, found);
    }
    found
}

async fn run_stream_with_reconnect(
    play_url: String,
    original_url: String,
    audio_tx: mpsc::SyncSender<PlayerMessage>,
    shutdown: Arc<AtomicBool>,
    context: PlaybackContext,
    skip_ads: bool,
) {
    let mut retry_count: u32 = 0;
    let mut retried = false;
    loop {
        if shutdown.load(Ordering::Relaxed) {
            break;
        }
        // Prefer the cached HLS session URL over the requested one.
        let current = context
            .hls_session_cache
            .lock()
            .unwrap()
            .get(&original_url)
            .cloned()
            .unwrap_or_else(|| play_url.clone());

        let config = stream::StreamConfig {
            url: current.clone(),
            original_url: original_url.clone(),
            audio_tx: audio_tx.clone(),
            shutdown: Arc::clone(&shutdown),
            context: context.clone(),
            emit_events: true,
            skip_ads,
            announce_playing: retried,
        };

        let started = std::time::Instant::now();
        let result = stream::run_stream(&config).await;
        // A stream that played a while earns a fresh set of retries.
        if started.elapsed() > Duration::from_secs(60) {
            retry_count = 0;
        }
        match result {
            Ok(()) => break,
            Err(e) => {
                if shutdown.load(Ordering::Relaxed) {
                    break;
                }
                {
                    let mut cache = context.hls_session_cache.lock().unwrap();
                    if cache.get(&original_url) == Some(&current) {
                        cache.remove(&original_url);
                    }
                }
                retry_count += 1;
                if retry_count > MAX_RETRIES {
                    error!("Max retries ({}) reached. Giving up.", MAX_RETRIES);
                    events::emit_error(
                        &context,
                        &format!("Connection lost after {} retries: {}", MAX_RETRIES, e),
                    );
                    events::emit_status(&context, PlaybackStatus::Stopped);
                    break;
                }
                let delay = std::cmp::min(1u64 << (retry_count - 1), MAX_BACKOFF_SECS);
                warn!("Stream error: {}. Reconnecting in {}s ({}/{})", e, delay, retry_count, MAX_RETRIES);
                retried = true;
                events::emit_status(&context, PlaybackStatus::Reconnecting);
                tokio::time::sleep(Duration::from_secs(delay)).await;
                if shutdown.load(Ordering::Relaxed) {
                    break;
                }
                events::emit_status(&context, PlaybackStatus::Connecting);
            }
        }
    }
}
