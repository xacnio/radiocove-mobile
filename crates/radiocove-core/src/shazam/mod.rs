//! Shazam signatures (vendored from SongRec, GPL-3.0-or-later) and the recognition request.

mod algorithm;
mod hanning;
mod signature_format;
mod user_agent;

use std::time::{Duration, SystemTime};

use rand::seq::IndexedRandom;
use serde_json::{json, Value};

use algorithm::SignatureGenerator;

/// A match from Shazam.
#[derive(Debug, Clone)]
pub struct ShazamMatch {
    pub artist: String,
    pub title: String,
    pub album: String,
    pub release_date: String,
    pub cover: String,
    pub song_link: String,
}

#[derive(Debug, thiserror::Error)]
pub enum ShazamError {
    #[error("no match")]
    NoMatch,
    #[error("{0}")]
    Request(String),
}

/// Mono 16 kHz signed samples in, a match out. Blocking network call is async here.
pub async fn recognize(samples_16k: &[i16]) -> Result<ShazamMatch, ShazamError> {
    let mut samples = samples_16k.to_vec();
    let remainder = samples.len() % 128;
    if remainder != 0 {
        samples.extend(std::iter::repeat_n(0, 128 - remainder));
    }
    let signature = SignatureGenerator::make_signature_from_buffer(&samples);
    let uri = signature
        .encode_to_uri()
        .map_err(|e| ShazamError::Request(e.to_string()))?;

    let timestamp_ms = SystemTime::now()
        .duration_since(SystemTime::UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or_default();
    let body = json!({
        "geolocation": { "altitude": 300, "latitude": 45, "longitude": 2 },
        "signature": {
            "samplems": (signature.number_samples as f32 / signature.sample_rate_hz as f32 * 1000.) as u32,
            "timestamp": timestamp_ms as u32,
            "uri": uri,
        },
        "timestamp": timestamp_ms as u32,
        "timezone": "Europe/Paris",
    });
    let url = format!(
        "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/{}/{}",
        uuid::Uuid::new_v4().hyphenated().to_string().to_uppercase(),
        uuid::Uuid::new_v4().hyphenated()
    );

    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(20))
        .build()
        .map_err(|e| ShazamError::Request(e.to_string()))?;

    let mut last_error = String::new();
    for attempt in 0..2 {
        if attempt > 0 {
            tokio::time::sleep(Duration::from_secs(2)).await;
        }
        let agent = user_agent::USER_AGENTS
            .choose(&mut rand::rng())
            .copied()
            .unwrap_or("Dalvik/2.1.0");
        let response = client
            .post(&url)
            .query(&[
                ("sync", "true"),
                ("webv3", "true"),
                ("sampling", "true"),
                ("connected", ""),
                ("shazamapiversion", "v3"),
                ("sharehub", "true"),
                ("video", "v3"),
            ])
            .header("User-Agent", agent)
            .header("Content-Language", "en_US")
            .json(&body)
            .send()
            .await;
        match response {
            Ok(response) if response.status().is_success() => {
                let value: Value = response
                    .json()
                    .await
                    .map_err(|e| ShazamError::Request(e.to_string()))?;
                return parse(&value);
            }
            Ok(response) => last_error = format!("HTTP {}", response.status()),
            Err(error) => last_error = error.to_string(),
        }
    }
    Err(ShazamError::Request(last_error))
}

fn parse(response: &Value) -> Result<ShazamMatch, ShazamError> {
    let matched = response["matches"].as_array().is_some_and(|m| !m.is_empty());
    let track = &response["track"];
    if !matched || track.is_null() {
        return Err(ShazamError::NoMatch);
    }
    let text = |value: &Value| value.as_str().unwrap_or_default().to_string();
    let metadata = track.pointer("/sections/0/metadata").and_then(Value::as_array);
    let album = metadata
        .and_then(|items| items.first())
        .map(|item| text(&item["text"]))
        .unwrap_or_default();
    let release_date = metadata
        .and_then(|items| items.iter().find(|item| item["title"] == "Released"))
        .map(|item| text(&item["text"]))
        .unwrap_or_default();
    let images = &track["images"];
    let cover = [&images["coverarthq"], &images["coverart"], &images["background"]]
        .into_iter()
        .find_map(|v| v.as_str().filter(|s| !s.is_empty()))
        .unwrap_or_default()
        .to_string();
    Ok(ShazamMatch {
        artist: track["subtitle"].as_str().unwrap_or("Unknown").to_string(),
        title: track["title"].as_str().unwrap_or("Unknown").to_string(),
        album,
        release_date,
        cover,
        song_link: text(&track["share"]["href"]),
    })
}

/// Point-sampled to 16 kHz, as the desktop app does.
pub fn to_16k_i16(samples: &[f32], sample_rate: u32) -> Vec<i16> {
    let ratio = (sample_rate.max(1) as f32) / 16000.0;
    let mut out = Vec::with_capacity((samples.len() as f32 / ratio) as usize + 1);
    let mut i = 0.0f32;
    while (i as usize) < samples.len() {
        out.push((samples[i as usize].clamp(-1.0, 1.0) * 32767.0) as i16);
        i += ratio;
    }
    out
}
