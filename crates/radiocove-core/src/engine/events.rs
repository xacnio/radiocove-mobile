use std::{
    collections::HashMap,
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
};

use super::types::{PlaybackStatus, StreamMetadata};

pub enum PlaybackEvent {
    Status(PlaybackStatus),
    Metadata(StreamMetadata),
    Error(String),
}

/// Events of one playback session; silenced once the session is replaced.
#[derive(Clone)]
pub struct PlaybackContext {
    pub hls_session_cache: Arc<Mutex<HashMap<String, String>>>,
    pub on_event: Arc<dyn Fn(PlaybackEvent) + Send + Sync>,
    pub live: Arc<AtomicBool>,
}

impl PlaybackContext {
    fn emit(&self, event: PlaybackEvent) {
        if self.live.load(Ordering::Relaxed) {
            (self.on_event)(event);
        }
    }
}

pub(crate) fn emit_status(context: &PlaybackContext, status: PlaybackStatus) {
    context.emit(PlaybackEvent::Status(status));
}

pub(crate) fn emit_metadata(context: &PlaybackContext, metadata: StreamMetadata) {
    context.emit(PlaybackEvent::Metadata(metadata));
}

pub(crate) fn emit_error(context: &PlaybackContext, message: &str) {
    context.emit(PlaybackEvent::Error(message.into()));
}
