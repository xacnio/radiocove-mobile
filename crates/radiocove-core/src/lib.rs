//! Radiocove's platform-independent core, shared by the phone apps.

pub mod backup;
pub mod catalog;
pub mod engine;
pub mod error;
pub mod history;
pub mod i18n;
pub mod images;
pub mod library;
pub mod metadata;
pub mod recognition;
pub mod runtime;
pub mod settings;
pub mod shazam;
pub mod stations;
pub mod storage;

pub use error::AppError;
