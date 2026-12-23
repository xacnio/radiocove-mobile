//! Station images kept on the device: uploads, web image picks and cached logos.
//! [`localize`] maps `file://` paths from another data folder (e.g. a restored backup) back by file name.

use std::path::{Path, PathBuf};
use std::time::Duration;

use base64::Engine as _;
use image::{imageops::FilterType, DynamicImage, ImageFormat};

use crate::error::AppError;

const MAX_DOWNLOAD: usize = 5 * 1024 * 1024;
const BROWSER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36";

fn err(error: impl std::fmt::Display) -> AppError {
    AppError::Settings(error.to_string())
}

pub fn file_url(path: &Path) -> String {
    let value = path.to_string_lossy().replace('\\', "/");
    if value.starts_with('/') {
        format!("file://{value}")
    } else {
        format!("file:///{value}")
    }
}

/// The local path of a `file://` favicon.
pub fn local_path(favicon: &str) -> Option<PathBuf> {
    let path = favicon.strip_prefix("file://")?;
    // Windows paths come as file:///C:/...
    let path = if path.len() > 3 && path.as_bytes()[2] == b':' { &path[1..] } else { path };
    Some(PathBuf::from(path))
}

/// Points a `file://` favicon at the images folder when its own path is gone.
pub fn localize(images_dir: &Path, favicon: &str) -> String {
    let Some(path) = local_path(favicon) else {
        return favicon.to_string();
    };
    if path.is_file() {
        return favicon.to_string();
    }
    match path.file_name().map(|name| images_dir.join(name)) {
        Some(candidate) if candidate.is_file() => file_url(&candidate),
        _ => favicon.to_string(),
    }
}

fn save_png(image: &DynamicImage, path: &Path) -> Result<(), AppError> {
    let dir = path.parent().unwrap_or(Path::new("."));
    std::fs::create_dir_all(dir).map_err(err)?;
    let mut temp = tempfile::NamedTempFile::new_in(dir).map_err(err)?;
    image
        .write_to(&mut std::io::BufWriter::new(temp.as_file_mut()), ImageFormat::Png)
        .map_err(err)?;
    temp.persist(path).map_err(err)?;
    Ok(())
}

fn fit(image: DynamicImage, size: u32) -> DynamicImage {
    if image.width() > size || image.height() > size {
        image.resize(size, size, FilterType::Lanczos3)
    } else {
        image
    }
}

/// A picked photo or file: fitted into 600×600 and stored as PNG.
pub fn save_upload(images_dir: &Path, bytes: &[u8]) -> Result<String, AppError> {
    let image = image::load_from_memory(bytes).map_err(err)?;
    let path = images_dir.join(format!("custom_{}.png", uuid::Uuid::new_v4()));
    save_png(&fit(image, 600), &path)?;
    Ok(file_url(&path))
}

fn extension_for(mime: &str) -> &'static str {
    let mime = mime.to_lowercase();
    if mime.contains("png") {
        "png"
    } else if mime.contains("webp") {
        "webp"
    } else if mime.contains("gif") {
        "gif"
    } else if mime.contains("svg") {
        "svg"
    } else if mime.contains("icon") {
        "ico"
    } else {
        "jpg"
    }
}

async fn fetch(url: &str, timeout: Duration) -> Result<(Vec<u8>, String), AppError> {
    if let Some(rest) = url.strip_prefix("data:") {
        let (meta, data) = rest.split_once(',').ok_or_else(|| err("bad data URI"))?;
        let bytes = if meta.ends_with(";base64") {
            base64::engine::general_purpose::STANDARD
                .decode(data.trim())
                .map_err(err)?
        } else {
            urlencoding::decode_binary(data.as_bytes()).into_owned()
        };
        let mime = meta.trim_end_matches(";base64").to_string();
        return Ok((bytes, mime));
    }
    let client = reqwest::Client::builder()
        .timeout(timeout)
        .user_agent(BROWSER_AGENT)
        .build()
        .map_err(err)?;
    let response = client
        .get(url)
        .send()
        .await
        .and_then(|r| r.error_for_status())
        .map_err(|e| AppError::Network(e.to_string()))?;
    let mime = response
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("image/jpeg")
        .to_string();
    if response.content_length().is_some_and(|len| len as usize > MAX_DOWNLOAD) {
        return Err(err("image too large"));
    }
    let bytes = response.bytes().await.map_err(|e| AppError::Network(e.to_string()))?;
    if bytes.len() > MAX_DOWNLOAD {
        return Err(err("image too large"));
    }
    Ok((bytes.to_vec(), mime))
}

/// An image from the web image search (an https URL or a data URI), stored as downloaded.
pub async fn download(images_dir: &Path, url: &str) -> Result<String, AppError> {
    let (bytes, mime) = fetch(url, Duration::from_secs(5)).await?;
    if bytes.len() < 100 {
        return Err(err("image too small"));
    }
    let millis = chrono::Utc::now().timestamp_millis();
    let path = images_dir.join(format!("custom_dl_{millis}.{}", extension_for(&mime)));
    std::fs::create_dir_all(images_dir).map_err(err)?;
    std::fs::write(&path, &bytes).map_err(err)?;
    Ok(file_url(&path))
}

/// A station logo from radio-browser.info, fitted into 64×64 (as the desktop does when adding).
pub async fn cache_logo(images_dir: &Path, url: &str) -> Option<String> {
    if !url.starts_with("http") {
        return None;
    }
    let (bytes, _) = fetch(url, Duration::from_secs(5)).await.ok()?;
    let image = image::load_from_memory(&bytes).ok()?;
    let hash = {
        use std::hash::{Hash, Hasher};
        let mut hasher = std::collections::hash_map::DefaultHasher::new();
        url.hash(&mut hasher);
        hasher.finish()
    };
    let path = images_dir.join(format!("cover_{hash:016x}.png"));
    save_png(&fit(image, 64), &path).ok()?;
    Some(file_url(&path))
}

/// Deletes an image this app stored, when no station uses it any more.
pub fn remove_if_owned(images_dir: &Path, favicon: &str) {
    if let Some(path) = local_path(favicon) {
        if path.parent() == Some(images_dir) {
            let _ = std::fs::remove_file(path);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn file_urls_round_trip_and_follow_moved_folders() {
        let dir = tempfile::tempdir().unwrap();
        let file = dir.path().join("custom_a.png");
        std::fs::write(&file, b"x").unwrap();
        assert_eq!(local_path(&file_url(&file)).unwrap(), file);
        let stale = "file:///data/user/0/old.app/files/images/custom_a.png";
        assert_eq!(local_path(&localize(dir.path(), stale)).unwrap(), file);
        assert_eq!(local_path("file:///C:/x/y.png").unwrap(), PathBuf::from("C:/x/y.png"));
    }
}
