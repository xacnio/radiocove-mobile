//! `settings.json`, the desktop format (camelCase) plus the phone's own keys.
//! Unknown keys are kept, so a file shared with the desktop app loses nothing.

use std::path::Path;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use crate::{error::AppError, storage::JsonFile};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    pub volume: f32,
    pub last_url: Option<String>,
    /// "manual", "name" or "country".
    #[serde(deserialize_with = "null_as_default")]
    pub sort_by: String,
    /// "asc" or "desc".
    #[serde(deserialize_with = "null_as_default")]
    pub sort_order: String,
    /// "en", "tr", "de"; none follows the system.
    pub language: Option<String>,
    /// "system", "dark" or "light".
    #[serde(deserialize_with = "null_as_default")]
    pub theme: String,
    /// Accent preset id (green, blue, purple, ...).
    #[serde(deserialize_with = "null_as_default")]
    pub accent_color: String,
    pub mix_accent: bool,
    pub station_grid: bool,
    pub hide_location: bool,
    pub hide_language: bool,
    pub hide_tags: bool,
    pub skip_ads: bool,
    pub auto_identify: bool,
    pub auto_identify_cooldown_success: u32,
    pub auto_identify_cooldown_fail: u32,
    /// Phone only: the desktop keeps the equalizer in memory.
    pub eq_enabled: bool,
    pub eq_gains: Vec<f32>,
    /// Phone only: keep playing when another app plays sound briefly (navigation prompts).
    pub duck_on_interruption: bool,
    pub auto_update: bool,
    pub keep_playing_on_close: bool,
    /// "library" or "favorites".
    pub last_view: Option<String>,
    /// Kind, value and title of the open filter.
    pub last_filter: Option<Vec<String>>,
    pub last_seen_version: Option<String>,
    #[serde(flatten)]
    pub other: Map<String, Value>,
}

/// The desktop writes `null` for unset choices.
fn null_as_default<'de, D, T>(deserializer: D) -> Result<T, D::Error>
where
    D: serde::Deserializer<'de>,
    T: Default + Deserialize<'de>,
{
    Ok(Option::<T>::deserialize(deserializer)?.unwrap_or_default())
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            volume: 0.8,
            last_url: None,
            sort_by: "manual".into(),
            sort_order: "asc".into(),
            language: None,
            theme: "system".into(),
            accent_color: "green".into(),
            mix_accent: false,
            station_grid: false,
            hide_location: false,
            hide_language: false,
            hide_tags: false,
            skip_ads: true,
            auto_identify: false,
            auto_identify_cooldown_success: 60,
            auto_identify_cooldown_fail: 30,
            eq_enabled: true,
            eq_gains: vec![0.0; crate::engine::eq::NUM_BANDS],
            duck_on_interruption: true,
            auto_update: true,
            keep_playing_on_close: false,
            last_view: None,
            last_filter: None,
            last_seen_version: None,
            other: Map::new(),
        }
    }
}

impl Settings {
    pub fn load(data_dir: &Path) -> Self {
        let mut settings = Self::file(data_dir).read().unwrap_or_default();
        settings.normalize();
        settings
    }

    pub fn save(&self, data_dir: &Path) -> Result<(), AppError> {
        let mut settings = self.clone();
        settings.normalize();
        Self::file(data_dir).update(|stored| *stored = settings).map(|_| ())
    }

    pub fn reset(data_dir: &Path) -> Result<Self, AppError> {
        let defaults = Self::default();
        Self::file(data_dir).replace(&defaults)?;
        Ok(defaults)
    }

    fn normalize(&mut self) {
        self.volume = self.volume.clamp(0.0, 1.0);
        if !["manual", "name", "country"].contains(&self.sort_by.as_str()) {
            self.sort_by = "manual".into();
        }
        if self.sort_order != "desc" {
            self.sort_order = "asc".into();
        }
        if !["system", "dark", "light"].contains(&self.theme.as_str()) {
            self.theme = "system".into();
        }
        if self.accent_color.is_empty() {
            self.accent_color = "green".into();
        }
        self.eq_gains.resize(crate::engine::eq::NUM_BANDS, 0.0);
        for gain in &mut self.eq_gains {
            *gain = gain.clamp(-12.0, 12.0);
        }
        self.auto_identify_cooldown_success = self.auto_identify_cooldown_success.clamp(10, 120);
        self.auto_identify_cooldown_fail = self.auto_identify_cooldown_fail.clamp(5, 60);
    }

    fn file(data_dir: &Path) -> JsonFile<Self> {
        JsonFile::open(data_dir.join("settings.json"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_desktop_settings_and_keeps_unknown_keys() {
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(
            dir.path().join("settings.json"),
            r#"{"volume":0.5,"lastUrl":null,"theme":null,"discordRpc":true,"sortBy":"name"}"#,
        )
        .unwrap();
        let mut settings = Settings::load(dir.path());
        assert_eq!(settings.volume, 0.5);
        assert_eq!(settings.theme, "system");
        assert_eq!(settings.sort_by, "name");
        settings.mix_accent = true;
        settings.save(dir.path()).unwrap();
        let raw = std::fs::read_to_string(dir.path().join("settings.json")).unwrap();
        assert!(raw.contains("\"discordRpc\": true"));
        assert!(Settings::load(dir.path()).mix_accent);
    }
}
