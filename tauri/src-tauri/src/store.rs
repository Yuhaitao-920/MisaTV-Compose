//! 轻量 JSON 文件存储：站点、订阅、历史、收藏、设置。对齐 Kotlin DesktopStore。
use crate::{models::{Site, LiveSource}, DesktopPaths};
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::PathBuf;

fn file(name: &str) -> PathBuf { DesktopPaths::config_dir().join(name) }

fn load<T: for<'de> Deserialize<'de> + Default>(name: &str) -> T {
    let p = file(name);
    match fs::read_to_string(&p) {
        Ok(s) => serde_json::from_str(&s).unwrap_or_default(),
        Err(_) => T::default(),
    }
}

fn save<T: Serialize + ?Sized>(name: &str, v: &T) -> Result<(), String> {
    let p = file(name);
    let s = serde_json::to_string_pretty(v).map_err(|e| e.to_string())?;
    fs::write(p, s).map_err(|e| e.to_string())
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HistoryItem {
    #[serde(default)] pub key: String,
    #[serde(default)] pub site: String,
    #[serde(default)] pub title: String,
    #[serde(default)] pub pic: String,
    #[serde(default)] pub play_id: String,
    #[serde(default)] pub flag: String,
    #[serde(default)] pub ts: i64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Settings {
    #[serde(default = "default_true")] pub danmaku: bool,
    #[serde(default = "default_true")] pub autoplay: bool,
    #[serde(default = "default_speed")] pub speed: f64,
    #[serde(default)] pub player_path: String,
    #[serde(default)] pub live_ua: String,
    // 内容过滤
    #[serde(default)] pub filter_enabled: bool,
    #[serde(default)] pub blocked_words: String,
    // 播放设置
    #[serde(default)] pub live_ua_global: String,
    #[serde(default)] pub assrt_token: String,
    // 跳过片头片尾
    #[serde(default = "default_skip")] pub skip_intro: i64,
    #[serde(default = "default_skip")] pub skip_outro: i64,
    // 直播 EPG
    #[serde(default)] pub epg_url: String,
    // TVBus / 房间
    #[serde(default)] pub room_url: String,
    // 外观
    #[serde(default = "default_theme")] pub theme: String,
}
fn default_true() -> bool { true }
fn default_speed() -> f64 { 1.0 }
fn default_skip() -> i64 { 0 }
fn default_theme() -> String { "dark".into() }

/// 导出全部配置为 JSON 备份文件。
pub fn export_bundle(path: &std::path::Path) -> Result<(), String> {
    if let Some(p) = path.parent() { fs::create_dir_all(p).map_err(|e| e.to_string())?; }
    let bundle = serde_json::json!({
        "sites": load_sites(),
        "liveSources": load_live_sources(),
        "history": load_history(),
        "favorites": load_favorites(),
        "settings": load_settings(),
        "version": 1,
    });
    let s = serde_json::to_string_pretty(&bundle).map_err(|e| e.to_string())?;
    fs::write(path, s).map_err(|e| e.to_string())
}

/// 从 JSON 备份恢复配置。
pub fn import_bundle(path: &std::path::Path) -> Result<(), String> {
    let s = fs::read_to_string(path).map_err(|e| e.to_string())?;
    let v: serde_json::Value = serde_json::from_str(&s).map_err(|e| e.to_string())?;
    if let Some(x) = v.get("sites") { save("sites.json", x)?; }
    if let Some(x) = v.get("liveSources") { save("live_sources.json", x)?; }
    if let Some(x) = v.get("history") { save("history.json", x)?; }
    if let Some(x) = v.get("favorites") { save("favorites.json", x)?; }
    if let Some(x) = v.get("settings") { save("settings.json", x)?; }
    Ok(())
}

pub fn load_sites() -> Vec<Site> { load("sites.json") }
pub fn save_sites(v: &[Site]) -> Result<(), String> { save("sites.json", v) }

pub fn load_live_sources() -> Vec<LiveSource> { load("live_sources.json") }
pub fn save_live_sources(v: &[LiveSource]) -> Result<(), String> { save("live_sources.json", v) }

pub fn load_history() -> Vec<HistoryItem> { load("history.json") }
pub fn save_history(v: &[HistoryItem]) -> Result<(), String> { save("history.json", v) }

pub fn add_history(item: HistoryItem) -> Result<Vec<HistoryItem>, String> {
    let mut v = load_history();
    v.retain(|h| h.key != item.key);
    v.insert(0, item);
    if v.len() > 200 { v.truncate(200); }
    save_history(&v)?;
    Ok(v)
}

pub fn clear_history() -> Result<(), String> { save_history(&[]) }

pub fn load_favorites() -> Vec<HistoryItem> { load("favorites.json") }
pub fn save_favorites(v: &[HistoryItem]) -> Result<(), String> { save("favorites.json", v) }

pub fn load_settings() -> Settings { load("settings.json") }
pub fn save_settings(s: &Settings) -> Result<(), String> { save("settings.json", s) }
