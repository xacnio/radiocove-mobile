//! Radiocove's core for the Android app (UniFFI).
//! Every call blocks (network up to ~10 s, `identify` up to ~25 s): call from a background thread.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use radiocove_core::{
    backup, catalog,
    engine::{
        eq,
        events::PlaybackEvent,
        types::{PlaybackStatus as CoreStatus, StreamMetadata},
        Engine,
    },
    error::AppError,
    history, i18n, images,
    library::{self, Library},
    metadata, recognition, runtime,
    settings::Settings as CoreSettings,
    stations::{self, Station as CoreStation},
};

uniffi::setup_scaffolding!();

// ---------------------------------------------------------------------------------------------
// Errors and state

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum RadiocoveError {
    #[error("{reason}")]
    Failed { reason: String },
}

impl From<AppError> for RadiocoveError {
    fn from(error: AppError) -> Self {
        RadiocoveError::Failed { reason: error.to_string() }
    }
}

type Result<T> = std::result::Result<T, RadiocoveError>;

fn failed(message: impl ToString) -> RadiocoveError {
    RadiocoveError::Failed { reason: message.to_string() }
}

struct App {
    data_dir: PathBuf,
    images_dir: PathBuf,
    library: Library,
    engine: Engine,
    listener: Arc<Mutex<Option<Arc<dyn PlayerListener>>>>,
    add_cancel: Mutex<Arc<AtomicBool>>,
}

static APP: OnceLock<App> = OnceLock::new();

fn app() -> &'static App {
    APP.get().expect("radiocove: start() was not called")
}

/// Once per process, before anything else. `images_dir` holds station images (keep it out of
/// caches the system may purge).
#[uniffi::export]
pub fn start(data_dir: String, images_dir: String) {
    #[cfg(target_os = "android")]
    android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(log::LevelFilter::Info)
            .with_tag("radiocove"),
    );
    let data_dir = PathBuf::from(data_dir);
    let images_dir = PathBuf::from(images_dir);
    let _ = std::fs::create_dir_all(&data_dir);
    let _ = std::fs::create_dir_all(&images_dir);
    let listener: Arc<Mutex<Option<Arc<dyn PlayerListener>>>> = Arc::default();
    let events = Arc::clone(&listener);
    let engine = Engine::new(Arc::new(move |event| {
        let Some(listener) = events.lock().unwrap().clone() else { return };
        match event {
            PlaybackEvent::Status(status) => listener.on_status(status.into()),
            PlaybackEvent::Metadata(meta) => listener.on_metadata(meta.into()),
            PlaybackEvent::Error(message) => listener.on_error(message),
        }
    }));
    let settings = CoreSettings::load(&data_dir);
    engine.set_skip_ads(settings.skip_ads);
    engine.queue().set_volume(gain(settings.volume));
    eq::set_all_gains(&settings.eq_gains);
    eq::set_enabled(settings.eq_enabled);
    let _ = APP.set(App {
        library: Library::open(data_dir.join(library::FILE_NAME)),
        data_dir,
        images_dir,
        engine,
        listener,
        add_cancel: Mutex::new(Arc::new(AtomicBool::new(false))),
    });
}

/// The desktop plays at volume² (a perceptual curve).
fn gain(volume: f32) -> f32 {
    let v = volume.clamp(0.0, 1.0);
    v * v
}

// ---------------------------------------------------------------------------------------------
// Settings

#[derive(Debug, Clone, uniffi::Record)]
pub struct Settings {
    pub volume: f32,
    pub last_url: Option<String>,
    pub sort_by: String,
    pub sort_order: String,
    pub language: Option<String>,
    pub theme: String,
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
    pub eq_enabled: bool,
    pub eq_gains: Vec<f32>,
    pub duck_on_interruption: bool,
    pub auto_update: bool,
    pub keep_playing_on_close: bool,
    pub last_view: Option<String>,
    pub last_filter: Option<Vec<String>>,
    pub last_seen_version: Option<String>,
}

impl From<CoreSettings> for Settings {
    fn from(s: CoreSettings) -> Self {
        Settings {
            volume: s.volume,
            last_url: s.last_url,
            sort_by: s.sort_by,
            sort_order: s.sort_order,
            language: s.language,
            theme: s.theme,
            accent_color: s.accent_color,
            mix_accent: s.mix_accent,
            station_grid: s.station_grid,
            hide_location: s.hide_location,
            hide_language: s.hide_language,
            hide_tags: s.hide_tags,
            skip_ads: s.skip_ads,
            auto_identify: s.auto_identify,
            auto_identify_cooldown_success: s.auto_identify_cooldown_success,
            auto_identify_cooldown_fail: s.auto_identify_cooldown_fail,
            eq_enabled: s.eq_enabled,
            eq_gains: s.eq_gains,
            duck_on_interruption: s.duck_on_interruption,
            auto_update: s.auto_update,
            keep_playing_on_close: s.keep_playing_on_close,
            last_view: s.last_view,
            last_filter: s.last_filter,
            last_seen_version: s.last_seen_version,
        }
    }
}

#[uniffi::export]
pub fn settings() -> Settings {
    CoreSettings::load(&app().data_dir).into()
}

/// Saves the whole record and applies what the engine uses (volume, ads, equalizer).
#[uniffi::export]
pub fn save_settings(settings: Settings) -> Result<()> {
    let app = app();
    let mut stored = CoreSettings::load(&app.data_dir);
    stored.volume = settings.volume;
    stored.last_url = settings.last_url;
    stored.sort_by = settings.sort_by;
    stored.sort_order = settings.sort_order;
    stored.language = settings.language;
    stored.theme = settings.theme;
    stored.accent_color = settings.accent_color;
    stored.mix_accent = settings.mix_accent;
    stored.station_grid = settings.station_grid;
    stored.hide_location = settings.hide_location;
    stored.hide_language = settings.hide_language;
    stored.hide_tags = settings.hide_tags;
    stored.skip_ads = settings.skip_ads;
    stored.auto_identify = settings.auto_identify;
    stored.auto_identify_cooldown_success = settings.auto_identify_cooldown_success;
    stored.auto_identify_cooldown_fail = settings.auto_identify_cooldown_fail;
    stored.eq_enabled = settings.eq_enabled;
    stored.eq_gains = settings.eq_gains;
    stored.duck_on_interruption = settings.duck_on_interruption;
    stored.auto_update = settings.auto_update;
    stored.keep_playing_on_close = settings.keep_playing_on_close;
    stored.last_view = settings.last_view;
    stored.last_filter = settings.last_filter;
    stored.last_seen_version = settings.last_seen_version;
    stored.save(&app.data_dir)?;
    app.engine.set_skip_ads(stored.skip_ads);
    app.engine.queue().set_volume(gain(stored.volume));
    eq::set_all_gains(&stored.eq_gains);
    eq::set_enabled(stored.eq_enabled);
    Ok(())
}

/// Factory reset: empties the library and the history, restores default settings.
#[uniffi::export]
pub fn factory_reset() -> Result<Settings> {
    let app = app();
    app.engine.stop();
    app.library.replace(&Vec::new())?;
    history::clear(&app.data_dir)?;
    let defaults = CoreSettings::reset(&app.data_dir)?;
    if let Ok(entries) = std::fs::read_dir(&app.images_dir) {
        for entry in entries.flatten() {
            let _ = std::fs::remove_file(entry.path());
        }
    }
    eq::set_all_gains(&defaults.eq_gains);
    eq::set_enabled(defaults.eq_enabled);
    app.engine.queue().set_volume(gain(defaults.volume));
    Ok(defaults.into())
}

// ---------------------------------------------------------------------------------------------
// Translations

#[derive(Debug, Clone, uniffi::Record)]
pub struct Language {
    pub code: String,
    pub name: String,
}

#[uniffi::export]
pub fn languages() -> Vec<Language> {
    i18n::languages().into_iter().map(|(code, name)| Language { code, name }).collect()
}

/// The language to show: the chosen one, else the system's (`tr-TR`) when translated, else en.
#[uniffi::export]
pub fn resolve_language(chosen: Option<String>, system: String) -> String {
    i18n::resolve(chosen.as_deref(), &system)
}

/// `section.key` → text, English filling gaps. Placeholders look like `{{count}}`.
#[uniffi::export]
pub fn strings(language: String) -> HashMap<String, String> {
    i18n::strings(&language)
}

// ---------------------------------------------------------------------------------------------
// Library

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Station {
    pub id: String,
    pub name: String,
    pub url: String,
    /// http(s) URL, `file://` path or data URI; empty when none.
    pub favicon: String,
    pub country: String,
    pub state: String,
    /// Comma separated.
    pub language: String,
    /// Comma separated.
    pub tags: String,
    pub codec: String,
    pub bitrate: u32,
    pub favorite: bool,
    pub fav_index: i32,
    pub all_index: i32,
    /// radio-browser.info verified it recently.
    pub verified: bool,
    pub clicks: u32,
}

fn to_station(s: CoreStation, images_dir: Option<&std::path::Path>) -> Station {
    let favicon = match images_dir {
        Some(dir) => images::localize(dir, &s.favicon),
        None => s.favicon,
    };
    Station {
        id: s.stationuuid,
        name: s.name,
        url: s.url_resolved,
        favicon,
        country: s.country,
        state: s.state,
        language: s.language,
        tags: s.tags,
        codec: s.codec,
        bitrate: s.bitrate,
        favorite: s.is_favorite,
        fav_index: s.fav_index,
        all_index: s.all_index,
        verified: s.lastcheckok == 1,
        clicks: s.clickcount,
    }
}

fn from_station(s: Station) -> CoreStation {
    CoreStation {
        stationuuid: s.id,
        name: s.name,
        url_resolved: s.url,
        favicon: s.favicon,
        country: s.country,
        state: s.state,
        language: s.language,
        tags: s.tags,
        codec: s.codec,
        bitrate: s.bitrate,
        is_favorite: s.favorite,
        fav_index: s.fav_index,
        all_index: s.all_index,
        lastcheckok: s.verified as i32,
        clickcount: s.clicks,
    }
}

fn library_stations() -> Result<Vec<CoreStation>> {
    Ok(app().library.read()?)
}

/// Every station, in manual (`allIndex`) order.
#[uniffi::export]
pub fn stations() -> Result<Vec<Station>> {
    let mut list = library_stations()?;
    list.sort_by_key(|s| s.all_index);
    let dir = &app().images_dir;
    Ok(list.into_iter().map(|s| to_station(s, Some(dir))).collect())
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum GroupKind {
    Category,
    Location,
    Language,
}

impl From<GroupKind> for catalog::GroupKind {
    fn from(kind: GroupKind) -> Self {
        match kind {
            GroupKind::Category => catalog::GroupKind::Category,
            GroupKind::Location => catalog::GroupKind::Location,
            GroupKind::Language => catalog::GroupKind::Language,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupValue {
    pub name: String,
    pub count: u32,
}

/// The sidebar's Categories / Locations / Languages lists.
#[uniffi::export]
pub fn station_groups(kind: GroupKind) -> Result<Vec<GroupValue>> {
    Ok(catalog::groups(&library_stations()?, kind.into())
        .into_iter()
        .map(|g| GroupValue { name: g.name, count: g.count })
        .collect())
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ListQuery {
    pub favorites: bool,
    pub filter_kind: Option<GroupKind>,
    pub filter_value: Option<String>,
    pub search: String,
    /// "manual", "name" or "country".
    pub sort_by: String,
    pub descending: bool,
}

fn core_query(query: ListQuery) -> catalog::ListQuery {
    catalog::ListQuery {
        favorites: query.favorites,
        filter: match (query.filter_kind, query.filter_value) {
            (Some(kind), Some(value)) => Some((kind.into(), value)),
            _ => None,
        },
        search: query.search,
        sort_by: query.sort_by,
        descending: query.descending,
    }
}

/// The station list as shown: view, filter, search and sort applied.
#[uniffi::export]
pub fn visible_stations(query: ListQuery) -> Result<Vec<Station>> {
    let dir = &app().images_dir;
    Ok(catalog::visible(&library_stations()?, &core_query(query))
        .into_iter()
        .map(|s| to_station(s, Some(dir)))
        .collect())
}

/// Drag and drop is allowed only on the whole list in manual order.
#[uniffi::export]
pub fn can_reorder(query: ListQuery) -> bool {
    core_query(query).can_reorder()
}

/// Saves a new manual order (station ids, top to bottom) for the library or the favorites.
#[uniffi::export]
pub fn reorder_stations(favorites: bool, order: Vec<String>) -> Result<()> {
    catalog::reorder(&app().library, favorites, &order)?;
    Ok(())
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StationInput {
    pub name: String,
    pub url: String,
    pub favicon: String,
    pub country: String,
    pub state: String,
    /// Comma separated.
    pub language: String,
    /// Comma separated.
    pub tags: String,
    pub favorite: bool,
}

impl From<StationInput> for catalog::StationInput {
    fn from(i: StationInput) -> Self {
        catalog::StationInput {
            name: i.name,
            url: i.url,
            favicon: i.favicon,
            country: i.country,
            state: i.state,
            language: i.language,
            tags: i.tags,
            favorite: i.favorite,
        }
    }
}

/// The editor's validation: a name and an http(s) URL with a host.
#[uniffi::export]
pub fn station_input_valid(name: String, url: String) -> bool {
    catalog::valid_input(&name, &url)
}

#[uniffi::export]
pub fn add_station(input: StationInput) -> Result<Station> {
    let app = app();
    Ok(to_station(catalog::add(&app.library, input.into())?, Some(&app.images_dir)))
}

#[uniffi::export]
pub fn edit_station(id: String, input: StationInput) -> Result<Station> {
    let app = app();
    Ok(to_station(catalog::edit(&app.library, &id, input.into())?, Some(&app.images_dir)))
}

#[uniffi::export]
pub fn delete_station(id: String) -> Result<()> {
    let app = app();
    catalog::delete(&app.library, &app.images_dir, &id)?;
    Ok(())
}

#[uniffi::export]
pub fn set_favorite(id: String, favorite: bool) -> Result<()> {
    catalog::set_favorite(&app().library, &id, favorite)?;
    Ok(())
}

#[uniffi::export]
pub fn set_station_image(id: String, favicon: String) -> Result<()> {
    catalog::set_favicon(&app().library, &id, &favicon)?;
    Ok(())
}

/// The editor's "Test": true when the URL answers with audio.
#[uniffi::export]
pub fn test_stream(url: String) -> bool {
    runtime::block_on(catalog::test_stream(&url))
}

// ---------------------------------------------------------------------------------------------
// Images

/// A picked photo: fitted into 600×600, stored as PNG. Returns the `file://` favicon.
#[uniffi::export]
pub fn save_image(bytes: Vec<u8>) -> Result<String> {
    Ok(images::save_upload(&app().images_dir, &bytes)?)
}

/// An image picked from the web search (https URL or data URI). Returns the `file://` favicon.
#[uniffi::export]
pub fn download_image(url: String) -> Result<String> {
    Ok(runtime::block_on(images::download(&app().images_dir, &url))?)
}

/// The Google Images page the image search loads in a web view ("{name} logo", square images).
#[uniffi::export]
pub fn image_search_url(query: String) -> String {
    format!(
        "https://www.google.com/search?q={}&udm=2&imgar=s",
        urlencoding_encode(&query)
    )
}

fn urlencoding_encode(text: &str) -> String {
    text.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => (b as char).to_string(),
            b' ' => "+".to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}

/// The script that collects image results from that page: returns a JSON array of sources.
#[uniffi::export]
pub fn image_search_script(attempt: u32) -> String {
    format!(
        r#"(function(){{window.scrollTo(0,{scroll});return JSON.stringify(Array.from(document.querySelectorAll('img[id^="dimg_"]')).filter(function(i){{var w=parseInt(i.getAttribute('width'))||i.naturalWidth;var h=parseInt(i.getAttribute('height'))||i.naturalHeight;return w>=100&&h>=100;}}).map(function(i){{return i.src;}}).filter(function(s){{return s&&((s.indexOf('data:image')===0&&s.length>1000)||s.indexOf('https://')===0);}}).slice(0,30));}})()"#,
        scroll = attempt * 1200
    )
}

// ---------------------------------------------------------------------------------------------
// Radio database (radio-browser.info)

#[derive(Debug, Clone, uniffi::Record)]
pub struct DatabaseQuery {
    pub name: String,
    pub country: String,
    pub state: String,
    pub language: String,
    pub tag: String,
    pub offset: u32,
    pub limit: u32,
    pub hide_broken: bool,
    pub only_verified: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DatabaseItem {
    pub name: String,
    pub count: u32,
}

fn some(text: String) -> Option<String> {
    (!text.trim().is_empty()).then_some(text)
}

#[uniffi::export]
pub fn database_search(query: DatabaseQuery) -> Result<Vec<Station>> {
    let found = runtime::block_on(stations::search(
        some(query.name),
        some(query.country),
        some(query.state),
        some(query.language),
        some(query.tag),
        Some(query.limit),
        Some(query.offset),
        Some(query.hide_broken),
        Some(query.only_verified),
    ))?;
    Ok(found.into_iter().map(|s| to_station(s, None)).collect())
}

/// Countries with 5+ stations, A–Z.
#[uniffi::export]
pub fn database_countries() -> Result<Vec<DatabaseItem>> {
    let mut items: Vec<DatabaseItem> = runtime::block_on(stations::countries())?
        .into_iter()
        .map(|c| DatabaseItem { name: c.name, count: c.stationcount })
        .collect();
    items.sort_by_key(|i| i.name.to_lowercase());
    Ok(items)
}

/// Languages with more than 5 stations, most stations first.
#[uniffi::export]
pub fn database_languages() -> Result<Vec<DatabaseItem>> {
    Ok(runtime::block_on(stations::languages())?
        .into_iter()
        .filter(|l| l.stationcount > 5)
        .map(|l| DatabaseItem { name: l.name, count: l.stationcount })
        .collect())
}

/// The 200 biggest tags with more than 10 stations.
#[uniffi::export]
pub fn database_tags() -> Result<Vec<DatabaseItem>> {
    Ok(runtime::block_on(stations::tags(Some(200)))?
        .into_iter()
        .filter(|t| t.stationcount > 10)
        .map(|t| DatabaseItem { name: t.name, count: t.stationcount })
        .collect())
}

#[uniffi::export]
pub fn database_states(country: String) -> Result<Vec<DatabaseItem>> {
    Ok(runtime::block_on(stations::states(country))?
        .into_iter()
        .map(|s| DatabaseItem { name: s.name, count: s.stationcount })
        .collect())
}

#[uniffi::export(with_foreign)]
pub trait ProgressListener: Send + Sync {
    fn on_progress(&self, done: u32, total: u32);
}

/// Per-station progress of [`add_database_stations`]: the name of the radio that just finished.
#[uniffi::export(with_foreign)]
pub trait AddListener: Send + Sync {
    fn on_added(&self, done: u32, total: u32, name: String);
}

/// Adds picked database stations to the library (logos cached first). Returns how many.
#[uniffi::export]
pub fn add_database_stations(picked: Vec<Station>, progress: Arc<dyn AddListener>) -> Result<u32> {
    let app = app();
    let cancel = Arc::new(AtomicBool::new(false));
    *app.add_cancel.lock().unwrap() = Arc::clone(&cancel);
    let picked = picked.into_iter().map(from_station).collect();
    Ok(runtime::block_on(catalog::add_from_database(
        &app.library,
        &app.images_dir,
        picked,
        cancel,
        move |done, total, name: &str| progress.on_added(done, total, name.to_string()),
    ))?)
}

#[uniffi::export]
pub fn cancel_add_database_stations() {
    app().add_cancel.lock().unwrap().store(true, Ordering::Relaxed);
}

// ---------------------------------------------------------------------------------------------
// Playback

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackStatus {
    Playing,
    Paused,
    Stopped,
    Connecting,
    Reconnecting,
}

impl From<CoreStatus> for PlaybackStatus {
    fn from(status: CoreStatus) -> Self {
        match status {
            CoreStatus::Playing => PlaybackStatus::Playing,
            CoreStatus::Paused => PlaybackStatus::Paused,
            CoreStatus::Stopped => PlaybackStatus::Stopped,
            CoreStatus::Connecting => PlaybackStatus::Connecting,
            CoreStatus::Reconnecting => PlaybackStatus::Reconnecting,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StreamInfo {
    /// "Artist - Title" from the stream; none until the first title.
    pub title: Option<String>,
    pub name: Option<String>,
    pub genre: Option<String>,
    /// The station's site (http/https only).
    pub url: Option<String>,
    /// kbps as the server reports it.
    pub bitrate: Option<String>,
    pub listeners: Option<String>,
}

impl From<StreamMetadata> for StreamInfo {
    fn from(m: StreamMetadata) -> Self {
        StreamInfo {
            title: m.title,
            name: m.icy_name,
            genre: m.icy_genre,
            url: m.icy_url.filter(|u| u.starts_with("http://") || u.starts_with("https://")),
            bitrate: m.icy_br,
            listeners: m.icy_listeners,
        }
    }
}

/// Engine events, from Rust threads.
#[uniffi::export(with_foreign)]
pub trait PlayerListener: Send + Sync {
    fn on_status(&self, status: PlaybackStatus);
    fn on_metadata(&self, info: StreamInfo);
    fn on_error(&self, message: String);
}

#[uniffi::export]
pub fn player_set_listener(listener: Arc<dyn PlayerListener>) {
    *app().listener.lock().unwrap() = Some(listener);
}

/// Starts (or switches to) a stream. Events follow through the listener.
#[uniffi::export]
pub fn player_play(url: String) {
    app().engine.play(&url);
}

/// Stops the stream and drops buffered audio.
#[uniffi::export]
pub fn player_stop() {
    app().engine.stop();
}

#[uniffi::export]
pub fn player_is_active() -> bool {
    app().engine.is_active()
}

/// 0..1, the slider position; the gain applied is its square.
#[uniffi::export]
pub fn player_set_volume(volume: f32) {
    app().engine.queue().set_volume(gain(volume));
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PcmChunk {
    pub sample_rate: u32,
    pub channels: u32,
    /// Interleaved 32-bit float samples, little endian.
    pub data: Vec<u8>,
    /// Drop what the output has buffered first (new station, skipped ad).
    pub flush: bool,
}

static CONVERTER: Mutex<Option<radiocove_core::engine::resample::Converter>> = Mutex::new(None);

/// The device's native output rate; `player_pull` always returns stereo at this rate.
#[uniffi::export]
pub fn player_set_output_rate(rate: u32) {
    let mut converter = CONVERTER.lock().unwrap();
    match converter.as_mut() {
        Some(c) => c.set_out_rate(rate),
        None => *converter = Some(radiocove_core::engine::resample::Converter::new(rate)),
    }
}

/// Up to `max_frames` stereo frames at the output rate, or None after `timeout_ms`.
/// Call from the audio output thread only.
#[uniffi::export]
pub fn player_pull(max_frames: u32, timeout_ms: u32) -> Option<PcmChunk> {
    let out = app()
        .engine
        .queue()
        .pull(max_frames as usize, Duration::from_millis(timeout_ms as u64))?;
    let mut guard = CONVERTER.lock().unwrap();
    let converter = guard.get_or_insert_with(|| radiocove_core::engine::resample::Converter::new(48000));
    if out.flush {
        converter.reset();
    }
    let samples = converter.process(out.rate, out.channels, &out.samples);
    let mut data = Vec::with_capacity(samples.len() * 4);
    for sample in &samples {
        data.extend_from_slice(&sample.to_le_bytes());
    }
    Some(PcmChunk { sample_rate: converter.out_rate(), channels: 2, data, flush: out.flush })
}

/// 0..1, smoothed level of what is being heard (drives the level bars).
#[uniffi::export]
pub fn player_level() -> f32 {
    app().engine.queue().level()
}

// ---------------------------------------------------------------------------------------------
// Equalizer

#[derive(Debug, Clone, uniffi::Record)]
pub struct EqPreset {
    /// Locale key suffix: equalizer.preset_{key}.
    pub key: String,
    pub gains: Vec<f32>,
}

/// Band centre frequencies in Hz.
#[uniffi::export]
pub fn eq_bands() -> Vec<u32> {
    eq::BAND_FREQS.iter().map(|f| *f as u32).collect()
}

#[uniffi::export]
pub fn eq_presets() -> Vec<EqPreset> {
    let preset = |key: &str, gains: [f32; 7]| EqPreset { key: key.into(), gains: gains.to_vec() };
    vec![
        preset("flat", [0., 0., 0., 0., 0., 0., 0.]),
        preset("bass", [6., 4., 1., 0., -1., -1., -2.]),
        preset("treble", [-2., -1., 0., 1., 3., 5., 6.]),
        preset("rock", [4., 2., -1., -2., 1., 3., 4.]),
        preset("pop", [-1., 1., 3., 3., 1., -1., -2.]),
        preset("live", [3., 0., -2., -2., 0., 2., 4.]),
        preset("classic", [3., 2., 0., -1., 0., 2., 3.]),
        preset("vocal", [-2., 0., 2., 4., 3., 1., -1.]),
    ]
}

/// Applies at once; save_settings keeps it.
#[uniffi::export]
pub fn eq_apply(enabled: bool, gains: Vec<f32>) {
    eq::set_all_gains(&gains);
    eq::set_enabled(enabled);
}

// ---------------------------------------------------------------------------------------------
// Songs: enrichment, recognition, history

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SongSource {
    pub name: String,
    pub link: String,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Song {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover: String,
    pub link: String,
    pub release_date: String,
    /// "Shazam", "iTunes" or "Shazam + iTunes".
    pub source: String,
    pub sources: Vec<SongSource>,
    pub station_name: String,
    /// RFC 3339.
    pub found_at: String,
}

impl From<history::Song> for Song {
    fn from(s: history::Song) -> Self {
        Song {
            title: s.title,
            artist: s.artist,
            album: s.album,
            cover: s.cover,
            link: s.song_link,
            release_date: s.release_date,
            source: s.source,
            sources: s.sources.into_iter().map(|(name, link)| SongSource { name, link }).collect(),
            station_name: s.station_name,
            found_at: s.found_at,
        }
    }
}

/// iTunes details for a stream title ("Artist - Title"); saved to history when found.
#[uniffi::export]
pub fn enrich(title: String, station_name: String) -> Option<Song> {
    let found = runtime::block_on(metadata::enrich(&title, &station_name))?;
    let _ = history::save_song(&app().data_dir, found.clone());
    Some(history::Song::from_value(&found).into())
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum IdentifyPhase {
    Recording,
    Retrying,
    Encoding,
    Sending,
}

#[uniffi::export(with_foreign)]
pub trait IdentifyListener: Send + Sync {
    fn on_phase(&self, phase: IdentifyPhase);
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum IdentifyResult {
    Found { song: Song },
    NoMatch,
    AlreadyRunning,
    NoAudio,
    Cancelled,
    Failed { message: String },
}

/// Listens to what is playing and asks Shazam (up to three 7 s tries). A match is saved to
/// history under `station_name`.
#[uniffi::export]
pub fn identify(station_name: String, listener: Arc<dyn IdentifyListener>) -> IdentifyResult {
    let app = app();
    let outcome = runtime::block_on(recognition::identify(app.engine.queue(), |phase| {
        listener.on_phase(match phase {
            recognition::Phase::Recording => IdentifyPhase::Recording,
            recognition::Phase::Retrying => IdentifyPhase::Retrying,
            recognition::Phase::Encoding => IdentifyPhase::Encoding,
            recognition::Phase::Sending => IdentifyPhase::Sending,
        })
    }));
    match outcome {
        recognition::Outcome::Found(value) => {
            let entry = history::history_entry(value, &station_name);
            let _ = history::save_song(&app.data_dir, entry.clone());
            IdentifyResult::Found { song: history::Song::from_value(&entry).into() }
        }
        recognition::Outcome::NoMatch => IdentifyResult::NoMatch,
        recognition::Outcome::AlreadyRunning => IdentifyResult::AlreadyRunning,
        recognition::Outcome::NoAudio => IdentifyResult::NoAudio,
        recognition::Outcome::Cancelled => IdentifyResult::Cancelled,
        recognition::Outcome::Failed(message) => IdentifyResult::Failed { message },
    }
}

#[uniffi::export]
pub fn cancel_identify() {
    recognition::cancel();
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct SongQuery {
    pub search: String,
    /// 0 all time, 1 today, 7 this week, 30 this month.
    pub days: u32,
    pub station: Option<String>,
    /// "Shazam" or "iTunes".
    pub source: Option<String>,
    /// "newest", "oldest", "title", "artist".
    pub sort: String,
}

/// The whole history, newest first.
#[uniffi::export]
pub fn songs() -> Result<Vec<Song>> {
    Ok(history::songs(&app().data_dir)?.into_iter().map(Into::into).collect())
}

#[uniffi::export]
pub fn filter_songs(query: SongQuery) -> Result<Vec<Song>> {
    let all = history::songs(&app().data_dir)?;
    let query = history::SongQuery {
        search: query.search,
        days: query.days,
        station: query.station,
        source: query.source,
        sort: query.sort,
    };
    Ok(history::filter(&all, &query).into_iter().map(Into::into).collect())
}

/// Station names in the history, A–Z.
#[uniffi::export]
pub fn song_stations() -> Result<Vec<String>> {
    Ok(history::stations(&history::songs(&app().data_dir)?))
}

#[uniffi::export]
pub fn delete_song(song: Song) -> Result<()> {
    history::delete(&app().data_dir, &song.title, &song.artist, &song.found_at)?;
    Ok(())
}

#[uniffi::export]
pub fn clear_songs() -> Result<()> {
    history::clear(&app().data_dir)?;
    Ok(())
}

// ---------------------------------------------------------------------------------------------
// Backups (zip, same format as the desktop app)

#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct BackupOptions {
    pub radios: bool,
    pub songs: bool,
    pub images: bool,
}

impl From<BackupOptions> for backup::BackupOptions {
    fn from(o: BackupOptions) -> Self {
        backup::BackupOptions { include_radios: o.radios, include_songs: o.songs, include_images: o.images }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct BackupInfo {
    pub radio_count: u32,
    pub song_count: u32,
    pub has_images: bool,
}

#[uniffi::export]
pub fn backup_analyze(path: String) -> Result<BackupInfo> {
    let info = backup::analyze(std::path::Path::new(&path))?;
    Ok(BackupInfo {
        radio_count: info.radio_count as u32,
        song_count: info.song_count as u32,
        has_images: info.has_images,
    })
}

/// Writes a backup zip to `path` (a file the app can write; copy it out afterwards).
#[uniffi::export]
pub fn backup_export(path: String, options: BackupOptions, progress: Arc<dyn ProgressListener>) -> Result<()> {
    let app = app();
    backup::export(
        std::path::Path::new(&path),
        &app.data_dir,
        &app.images_dir,
        &app.library,
        options.into(),
        |percent| progress.on_progress(percent, 100),
    )?;
    Ok(())
}

#[uniffi::export]
pub fn backup_restore(path: String, options: BackupOptions, progress: Arc<dyn ProgressListener>) -> Result<()> {
    let app = app();
    if !(options.radios || options.songs) {
        return Err(failed("nothing selected"));
    }
    backup::restore(
        std::path::Path::new(&path),
        &app.data_dir,
        &app.images_dir,
        &app.library,
        options.into(),
        |percent| progress.on_progress(percent, 100),
    )?;
    Ok(())
}
