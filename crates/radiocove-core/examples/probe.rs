//! Plays a stream into the queue for a few seconds: cargo run -p radiocove-core --example probe -- <url>
use std::sync::Arc;
use std::time::{Duration, Instant};

use radiocove_core::engine::{events::PlaybackEvent, Engine};

fn main() {
    let url = std::env::args().nth(1).expect("stream url");
    let engine = Engine::new(Arc::new(|event| match event {
        PlaybackEvent::Status(s) => println!("status {s:?}"),
        PlaybackEvent::Metadata(m) => println!("meta {m:?}"),
        PlaybackEvent::Error(e) => println!("error {e}"),
    }));
    engine.play(&url);
    let start = Instant::now();
    let mut frames = 0usize;
    let mut rate = 0;
    while start.elapsed() < Duration::from_secs(8) {
        if let Some(out) = engine.queue().pull(4096, Duration::from_millis(200)) {
            if out.channels > 0 {
                frames += out.samples.len() / out.channels as usize;
                rate = out.rate;
            }
        }
    }
    println!("pulled {frames} frames at {rate} Hz, level {:.2}", engine.queue().level());
    engine.stop();
}
