//! Translations from `locales/`.
//! Keys are flattened to `section.key` (`player.status.playing`).

use std::collections::HashMap;

use serde_json::Value;

const LANGUAGES: [(&str, &str); 3] = [
    ("en", include_str!("../locales/en.json")),
    ("tr", include_str!("../locales/tr.json")),
    ("de", include_str!("../locales/de.json")),
];

/// (code, native name) of every language.
pub fn languages() -> Vec<(String, String)> {
    LANGUAGES
        .iter()
        .map(|(code, text)| {
            let name = serde_json::from_str::<Value>(text)
                .ok()
                .and_then(|v| v["common"]["language_name"].as_str().map(str::to_string))
                .unwrap_or_else(|| code.to_string());
            (code.to_string(), name)
        })
        .collect()
}

/// The language to use: the chosen one, else the system's when translated, else English.
pub fn resolve(chosen: Option<&str>, system: &str) -> String {
    let known = |code: &str| LANGUAGES.iter().any(|(c, _)| *c == code);
    if let Some(chosen) = chosen.filter(|c| known(c)) {
        return chosen.to_string();
    }
    let prefix = system.split(['-', '_']).next().unwrap_or_default().to_lowercase();
    if known(&prefix) { prefix } else { "en".into() }
}

/// Every string of a language, English filling the gaps.
pub fn strings(language: &str) -> HashMap<String, String> {
    let mut out = HashMap::new();
    let load = |out: &mut HashMap<String, String>, code: &str| {
        if let Some((_, text)) = LANGUAGES.iter().find(|(c, _)| *c == code) {
            if let Ok(value) = serde_json::from_str::<Value>(text) {
                flatten("", &value, out);
            }
        }
    };
    load(&mut out, "en");
    if language != "en" {
        load(&mut out, language);
    }
    out
}

fn flatten(prefix: &str, value: &Value, out: &mut HashMap<String, String>) {
    match value {
        Value::Object(map) => {
            for (key, value) in map {
                let key = if prefix.is_empty() { key.clone() } else { format!("{prefix}.{key}") };
                flatten(&key, value, out);
            }
        }
        Value::String(text) => {
            out.insert(prefix.to_string(), text.clone());
        }
        _ => {}
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_language_has_the_english_keys() {
        let english = strings("en");
        assert_eq!(english["player.status.playing"], "Playing");
        for (code, _) in languages() {
            let text = LANGUAGES.iter().find(|(c, _)| *c == code).unwrap().1;
            let mut own = HashMap::new();
            flatten("", &serde_json::from_str(text).unwrap(), &mut own);
            let only_english: Vec<_> = english.keys().filter(|k| !own.contains_key(*k)).collect();
            assert!(only_english.is_empty(), "{code} misses {only_english:?}");
        }
        assert_eq!(resolve(None, "tr-TR"), "tr");
        assert_eq!(resolve(Some("de"), "tr-TR"), "de");
        assert_eq!(resolve(None, "fr_FR"), "en");
    }
}
