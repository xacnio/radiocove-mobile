//! Identified songs history (`identified_songs.json`, same format as the desktop app).

use std::path::Path;

use serde_json::{json, Value};

use crate::{error::AppError, storage::JsonFile};

const HISTORY: &str = "identified_songs.json";

pub fn history_file(data_dir: &Path) -> JsonFile<Vec<Value>> {
    JsonFile::open(data_dir.join(HISTORY))
}

pub fn save_song(data_dir: &Path, song: Value) -> Result<Vec<Value>, AppError> {
    history_file(data_dir).update(|songs| merge_song(songs, song))
}

fn merge_song(songs: &mut Vec<Value>, song: Value) {
    let mut new_song = song;
    let current_source_name = new_song["source"].as_str().unwrap_or("Unknown").to_string();
    let current_link = new_song["song_link"].as_str().unwrap_or("").to_string();

    if new_song["sources"].is_null() {
        new_song["sources"] = serde_json::json!([{
            "name": current_source_name,
            "link": current_link
        }]);
    }

    // A repeat of the latest song adds a source instead of a new entry.
    if let Some(last_song) = songs.get_mut(0) {
        if last_song["artist"] == new_song["artist"] && last_song["title"] == new_song["title"] {
            if let Some(sources) = last_song["sources"].as_array_mut() {
                let already_has_source = sources.iter().any(|s| s["name"] == current_source_name);
                if already_has_source {
                    return;
                } else {
                    sources.push(serde_json::json!({
                        "name": current_source_name,
                        "link": current_link
                    }));

                    let old_source = last_song["source"].as_str().unwrap_or("");
                    if !old_source.contains(&current_source_name) {
                        last_song["source"] = serde_json::Value::String(format!(
                            "{} + {}",
                            old_source, current_source_name
                        ));
                    }

                    if last_song["song_link"].as_str().unwrap_or("").is_empty() {
                        last_song["song_link"] = serde_json::Value::String(current_link);
                    }

                    last_song["found_at"] = new_song["found_at"].clone();
                }
            } else {
                let old_source = last_song["source"].as_str().unwrap_or("").to_string();
                let old_link = last_song["song_link"].as_str().unwrap_or("").to_string();

                if old_source == current_source_name {
                    return;
                }

                last_song["sources"] = serde_json::json!([
                    { "name": old_source.clone(), "link": old_link },
                    { "name": current_source_name.clone(), "link": current_link }
                ]);
                last_song["source"] =
                    serde_json::Value::String(format!("{} + {}", old_source, current_source_name));
            }
        } else {
            let exists_already = songs.iter().take(10).any(|item| {
                item["artist"] == new_song["artist"]
                    && item["title"] == new_song["title"]
                    && item["source"]
                        .as_str()
                        .unwrap_or("")
                        .contains(&current_source_name)
            });

            if exists_already {
                return;
            }

            songs.insert(0, new_song);
        }
    } else {
        songs.insert(0, new_song);
    }
    songs.truncate(100);
}

pub fn delete_song(data_dir: &Path, song: &Value) -> Result<Vec<Value>, AppError> {
    history_file(data_dir).update(|songs| {
        songs.retain(|saved| {
            saved["title"] != song["title"]
                || saved["artist"] != song["artist"]
                || saved["found_at"] != song["found_at"]
        })
    })
}

pub fn history_entry(mut song: Value, station: &str) -> Value {
    song["source"] = json!("Shazam");
    song["station_name"] = json!(station);
    song["found_at"] = json!(chrono::Local::now().to_rfc3339());
    song
}

pub fn days_since(timestamp: &str) -> Option<i64> {
    let date = chrono::DateTime::parse_from_rfc3339(timestamp).ok()?;
    Some(
        chrono::Local::now()
            .date_naive()
            .signed_duration_since(date.with_timezone(&chrono::Local).date_naive())
            .num_days(),
    )
}

pub fn song_timestamp(timestamp: &str) -> Option<i64> {
    chrono::DateTime::parse_from_rfc3339(timestamp)
        .ok()
        .map(|date| date.timestamp_millis())
}

/// A history entry as the screens show it.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Song {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover: String,
    pub song_link: String,
    pub release_date: String,
    pub source: String,
    /// (name, link) of every source that found it; links are http(s) or empty.
    pub sources: Vec<(String, String)>,
    pub station_name: String,
    pub found_at: String,
}

fn text(value: &Value) -> String {
    value.as_str().unwrap_or_default().to_string()
}

/// Cover with the desktop's fallbacks (Spotify, then Apple Music artwork).
pub fn cover_url(song: &Value) -> String {
    let cover = text(&song["cover"]);
    if !cover.is_empty() {
        return cover;
    }
    if let Some(url) = song.pointer("/spotify/album/images/0/url").and_then(Value::as_str) {
        return url.to_string();
    }
    song.pointer("/apple_music/artwork/url")
        .and_then(Value::as_str)
        .map(|u| u.replace("{w}", "300").replace("{h}", "300"))
        .unwrap_or_default()
}

impl Song {
    pub fn from_value(value: &Value) -> Self {
        let mut sources: Vec<(String, String)> = value["sources"]
            .as_array()
            .map(|items| items.iter().map(|s| (text(&s["name"]), text(&s["link"]))).collect())
            .unwrap_or_default();
        if sources.is_empty() && !text(&value["source"]).is_empty() {
            sources.push((text(&value["source"]), text(&value["song_link"])));
        }
        Song {
            title: text(&value["title"]),
            artist: text(&value["artist"]),
            album: text(&value["album"]),
            cover: cover_url(value),
            song_link: text(&value["song_link"]),
            release_date: text(&value["release_date"]),
            source: text(&value["source"]),
            sources,
            station_name: text(&value["station_name"]),
            found_at: text(&value["found_at"]),
        }
    }
}

pub fn songs(data_dir: &Path) -> Result<Vec<Song>, AppError> {
    Ok(history_file(data_dir).read()?.iter().map(Song::from_value).collect())
}

pub fn delete(data_dir: &Path, title: &str, artist: &str, found_at: &str) -> Result<(), AppError> {
    delete_song(data_dir, &json!({ "title": title, "artist": artist, "found_at": found_at })).map(|_| ())
}

pub fn clear(data_dir: &Path) -> Result<(), AppError> {
    history_file(data_dir).replace(&Vec::new())
}

#[derive(Debug, Clone, Default)]
pub struct SongQuery {
    pub search: String,
    /// 0 = all time, else entries younger than this many calendar days (1, 7, 30).
    pub days: u32,
    pub station: Option<String>,
    /// "Shazam" or "iTunes": a substring of `source` ("Shazam + iTunes").
    pub source: Option<String>,
    /// "newest", "oldest", "title", "artist".
    pub sort: String,
}

pub fn filter(songs: &[Song], query: &SongQuery) -> Vec<Song> {
    let search = query.search.trim().to_lowercase();
    let mut list: Vec<Song> = songs
        .iter()
        .filter(|s| {
            search.is_empty()
                || s.title.to_lowercase().contains(&search)
                || s.artist.to_lowercase().contains(&search)
        })
        .filter(|s| {
            query.days == 0
                || days_since(&s.found_at).is_some_and(|d| d >= 0 && d < query.days as i64)
        })
        .filter(|s| query.station.as_ref().is_none_or(|st| &s.station_name == st))
        .filter(|s| query.source.as_ref().is_none_or(|src| s.source.contains(src.as_str())))
        .cloned()
        .collect();
    let time = |s: &Song| song_timestamp(&s.found_at).unwrap_or(0);
    match query.sort.as_str() {
        "oldest" => list.sort_by_key(time),
        "title" => list.sort_by_key(|s| s.title.to_lowercase()),
        "artist" => list.sort_by_key(|s| s.artist.to_lowercase()),
        _ => list.sort_by_key(|s| std::cmp::Reverse(time(s))),
    }
    list
}

/// Distinct station names, A–Z.
pub fn stations(songs: &[Song]) -> Vec<String> {
    let mut names: Vec<String> = songs
        .iter()
        .map(|s| s.station_name.clone())
        .filter(|n| !n.is_empty())
        .collect::<std::collections::BTreeSet<_>>()
        .into_iter()
        .collect();
    names.sort_by_key(|n| n.to_lowercase());
    names
}
