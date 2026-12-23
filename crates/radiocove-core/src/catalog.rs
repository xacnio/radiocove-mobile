//! Library operations behind the station list, as the desktop's main view does them.

use std::collections::BTreeMap;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use std::time::Duration;

use futures_util::{stream, StreamExt};

use crate::{
    error::AppError,
    images,
    library::{self, Library},
    stations::Station,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GroupKind {
    /// Station tags.
    Category,
    /// Station country.
    Location,
    Language,
}

impl GroupKind {
    fn field(self, station: &Station) -> &str {
        match self {
            GroupKind::Category => &station.tags,
            GroupKind::Location => &station.country,
            GroupKind::Language => &station.language,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GroupValue {
    pub name: String,
    pub count: u32,
}

fn values(text: &str) -> impl Iterator<Item = &str> {
    text.split(',').map(str::trim).filter(|v| !v.is_empty())
}

/// Distinct values of a group with their station counts, merged ignoring case, sorted by name.
pub fn groups(stations: &[Station], kind: GroupKind) -> Vec<GroupValue> {
    let mut found: BTreeMap<String, GroupValue> = BTreeMap::new();
    for station in stations {
        let mut seen = std::collections::HashSet::new();
        for value in values(kind.field(station)) {
            let key = value.to_lowercase();
            if !seen.insert(key.clone()) {
                continue;
            }
            found
                .entry(key)
                .or_insert_with(|| GroupValue { name: value.to_string(), count: 0 })
                .count += 1;
        }
    }
    found.into_values().collect()
}

#[derive(Debug, Clone, Default)]
pub struct ListQuery {
    pub favorites: bool,
    pub filter: Option<(GroupKind, String)>,
    pub search: String,
    /// "manual", "name" or "country".
    pub sort_by: String,
    pub descending: bool,
}

impl ListQuery {
    /// Manual reordering works only on the whole, unsorted list.
    pub fn can_reorder(&self) -> bool {
        self.filter.is_none() && self.search.trim().is_empty() && self.sort_by == "manual"
    }
}

pub fn visible(stations: &[Station], query: &ListQuery) -> Vec<Station> {
    let search = query.search.trim().to_lowercase();
    let mut list: Vec<Station> = stations
        .iter()
        .filter(|s| !query.favorites || s.is_favorite)
        .filter(|s| match &query.filter {
            Some((kind, value)) => values(kind.field(s)).any(|v| v.eq_ignore_ascii_case(value) || v.to_lowercase() == value.to_lowercase()),
            None => true,
        })
        .filter(|s| search.is_empty() || s.name.to_lowercase().contains(&search))
        .cloned()
        .collect();
    match query.sort_by.as_str() {
        "name" => list.sort_by_key(|s| s.name.to_lowercase()),
        "country" => list.sort_by_key(|s| (s.country.to_lowercase(), s.name.to_lowercase())),
        _ => {
            if query.favorites {
                list.sort_by_key(|s| s.fav_index);
            } else {
                list.sort_by_key(|s| s.all_index);
            }
        }
    }
    if query.descending && query.sort_by != "manual" {
        list.reverse();
    }
    list
}

/// Renumbers the list (or the favorites) in the order given, 1..n.
pub fn reorder(library: &Library, favorites: bool, order: &[String]) -> Result<Vec<Station>, AppError> {
    library.update(|stations| {
        for (index, id) in order.iter().enumerate() {
            if let Some(station) = stations.iter_mut().find(|s| &s.stationuuid == id) {
                if favorites {
                    station.fav_index = index as i32 + 1;
                } else {
                    station.all_index = index as i32 + 1;
                }
            }
        }
    })
}

pub struct StationInput {
    pub name: String,
    pub url: String,
    pub favicon: String,
    pub country: String,
    pub state: String,
    pub language: String,
    pub tags: String,
    pub favorite: bool,
}

/// The editor's check: a name, and an http(s) URL with a host.
pub fn valid_input(name: &str, url: &str) -> bool {
    !name.trim().is_empty()
        && url::Url::parse(url.trim())
            .is_ok_and(|u| matches!(u.scheme(), "http" | "https") && u.host_str().is_some_and(|h| !h.is_empty()))
}

pub fn add(library: &Library, input: StationInput) -> Result<Station, AppError> {
    if !valid_input(&input.name, &input.url) {
        return Err(AppError::InvalidState("invalid station".into()));
    }
    let station = Station {
        stationuuid: uuid::Uuid::new_v4().to_string(),
        name: input.name.trim().to_string(),
        url_resolved: input.url.trim().to_string(),
        favicon: input.favicon,
        country: input.country.trim().to_string(),
        state: input.state.trim().to_string(),
        language: input.language,
        tags: input.tags,
        is_favorite: input.favorite,
        ..Station::default()
    };
    let id = station.stationuuid.clone();
    let stations = library.update(|stations| library::push(stations, station))?;
    stations
        .into_iter()
        .find(|s| s.stationuuid == id)
        .ok_or_else(|| AppError::InvalidState("station not saved".into()))
}

pub fn edit(library: &Library, id: &str, input: StationInput) -> Result<Station, AppError> {
    if !valid_input(&input.name, &input.url) {
        return Err(AppError::InvalidState("invalid station".into()));
    }
    let mut found = None;
    library.update(|stations| {
        if let Some(station) = stations.iter_mut().find(|s| s.stationuuid == id) {
            station.name = input.name.trim().to_string();
            station.url_resolved = input.url.trim().to_string();
            station.favicon = input.favicon;
            station.country = input.country.trim().to_string();
            station.state = input.state.trim().to_string();
            station.language = input.language;
            station.tags = input.tags;
            station.is_favorite = input.favorite;
            found = Some(station.clone());
        }
    })?;
    found.ok_or_else(|| AppError::InvalidState("No radios found".into()))
}

pub fn set_favicon(library: &Library, id: &str, favicon: &str) -> Result<(), AppError> {
    library
        .update(|stations| {
            if let Some(station) = stations.iter_mut().find(|s| s.stationuuid == id) {
                station.favicon = favicon.to_string();
            }
        })
        .map(|_| ())
}

pub fn set_favorite(library: &Library, id: &str, favorite: bool) -> Result<(), AppError> {
    library
        .update(|stations| {
            let next = stations.iter().map(|s| s.fav_index).max().unwrap_or(0) + 1;
            if let Some(station) = stations.iter_mut().find(|s| s.stationuuid == id) {
                if favorite && !station.is_favorite {
                    // New favorites go to the end of the favorites order.
                    station.fav_index = next;
                }
                station.is_favorite = favorite;
            }
        })
        .map(|_| ())
}

pub fn delete(library: &Library, images_dir: &Path, id: &str) -> Result<(), AppError> {
    let mut removed = None;
    let stations = library.update(|stations| {
        if let Some(index) = stations.iter().position(|s| s.stationuuid == id) {
            removed = Some(stations.remove(index));
        }
    })?;
    if let Some(station) = removed {
        if !stations.iter().any(|s| s.favicon == station.favicon) {
            images::remove_if_owned(images_dir, &station.favicon);
        }
    }
    Ok(())
}

/// Stations picked in the radio database: logos cached (15 at a time), then added in one write.
/// Returns how many were added; stops early when `cancel` is set.
pub async fn add_from_database(
    library: &Library,
    images_dir: &Path,
    picked: Vec<Station>,
    cancel: Arc<AtomicBool>,
    progress: impl Fn(u32, u32, &str) + Send + Sync,
) -> Result<u32, AppError> {
    let total = picked.len() as u32;
    let done = AtomicU32::new(0);
    progress(0, total, "");
    let prepared: Vec<Station> = stream::iter(picked)
        .map(|mut station| {
            let cancel = Arc::clone(&cancel);
            let done = &done;
            let progress = &progress;
            async move {
                if cancel.load(Ordering::Relaxed) {
                    return None;
                }
                if let Some(local) = images::cache_logo(images_dir, &station.favicon).await {
                    station.favicon = local;
                }
                progress(done.fetch_add(1, Ordering::Relaxed) + 1, total, station.name.trim());
                station.stationuuid = uuid::Uuid::new_v4().to_string();
                station.is_favorite = false;
                Some(station)
            }
        })
        .buffered(15)
        .filter_map(|s| async move { s })
        .collect()
        .await;
    if cancel.load(Ordering::Relaxed) && prepared.is_empty() {
        return Ok(0);
    }
    let count = prepared.len() as u32;
    library.update(|stations| {
        for station in prepared {
            library::push(stations, station);
        }
    })?;
    Ok(count)
}

/// The editor's "Test": a 2xx answer that is not a web page and sends some data.
pub async fn test_stream(url: &str) -> bool {
    let Ok(client) = reqwest::Client::builder()
        .timeout(Duration::from_secs(10))
        .user_agent("Radiocove/1.0")
        .build()
    else {
        return false;
    };
    let Ok(response) = client.get(url.trim()).send().await else {
        return false;
    };
    if !response.status().is_success() {
        return false;
    }
    let html = response
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|v| v.to_lowercase().contains("text/html"));
    if html {
        return false;
    }
    let mut body = response.bytes_stream();
    matches!(
        tokio::time::timeout(Duration::from_secs(10), body.next()).await,
        Ok(Some(Ok(chunk))) if !chunk.is_empty()
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn station(name: &str, country: &str, tags: &str, all: i32) -> Station {
        Station {
            stationuuid: name.into(),
            name: name.into(),
            country: country.into(),
            tags: tags.into(),
            all_index: all,
            ..Station::default()
        }
    }

    #[test]
    fn groups_merge_case_and_filters_match_values() {
        let list = vec![
            station("B", "Turkey", "pop, Rock", 2),
            station("A", "turkey", "rock", 1),
            station("C", "Germany", "jazz", 3),
        ];
        let tags = groups(&list, GroupKind::Category);
        assert_eq!(tags.iter().map(|g| (g.name.as_str(), g.count)).collect::<Vec<_>>(), [("jazz", 1), ("pop", 1), ("Rock", 2)]);
        let query = ListQuery { filter: Some((GroupKind::Location, "turkey".into())), sort_by: "manual".into(), ..Default::default() };
        let names: Vec<_> = visible(&list, &query).into_iter().map(|s| s.name).collect();
        assert_eq!(names, ["A", "B"]);
        let query = ListQuery { sort_by: "name".into(), descending: true, ..Default::default() };
        assert_eq!(visible(&list, &query)[0].name, "C");
        assert!(valid_input("x", "https://a.b/live"));
        assert!(!valid_input("x", "ftp://a.b/live"));
        assert!(!valid_input(" ", "https://a.b"));
    }
}
