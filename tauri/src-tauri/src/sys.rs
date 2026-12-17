//! 系统能力：路径、日志读取、本地视频扫描、配置备份、外部打开、网盘 Cookie 存取。
//! 支撑工具页与设置子页的真实功能（对齐 Kotlin DesktopPaths / FeatureServices）。
use crate::{store, DesktopPaths};
use serde::Serialize;
use std::fs;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct AppPaths {
    pub data_dir: String,
    pub logs_dir: String,
    pub cache_dir: String,
    pub payloads_dir: String,
    pub shims_dir: String,
    pub subscription_file: String,
    pub backup_file: String,
}

fn s(p: &Path) -> String { p.to_string_lossy().to_string() }

pub fn app_paths() -> AppPaths {
    AppPaths {
        data_dir: s(&DesktopPaths::data_dir()),
        logs_dir: s(&DesktopPaths::logs_dir()),
        cache_dir: s(&DesktopPaths::spider_cache_dir()),
        payloads_dir: s(&DesktopPaths::payloads_dir()),
        shims_dir: s(&DesktopPaths::shims_dir()),
        subscription_file: s(&DesktopPaths::config_dir().join("sites.json")),
        backup_file: s(&DesktopPaths::config_dir().join("backup/misatv-backup.json")),
    }
}

/// 读取最新日志文件（末尾 20000 字符）。
pub fn log_read() -> String {
    let dir = DesktopPaths::logs_dir();
    let mut files: Vec<PathBuf> = match fs::read_dir(&dir) {
        Ok(rd) => rd.filter_map(|e| e.ok().map(|e| e.path()))
            .filter(|p| p.file_name().map(|n| n.to_string_lossy().starts_with("log-")).unwrap_or(false))
            .collect(),
        Err(_) => vec![],
    };
    files.sort_by(|a, b| b.file_name().cmp(&a.file_name()));
    if let Some(p) = files.first() {
        match fs::read_to_string(p) {
            Ok(txt) => {
                let chars: Vec<char> = txt.chars().collect();
                let start = chars.len().saturating_sub(20_000);
                return chars[start..].iter().collect();
            }
            Err(e) => return format!("读取日志失败: {}", e),
        }
    }
    "暂无日志".into()
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VideoFile {
    pub name: String,
    pub path: String,
    pub size_mb: u64,
}

/// 扫描用户目录下的视频文件（Videos/Downloads，深度 3）。
pub fn scan_videos() -> Vec<VideoFile> {
    let home = std::env::var("USERPROFILE").or_else(|_| std::env::var("HOME")).unwrap_or_default();
    let exts = ["mp4", "mkv", "avi", "mov", "ts", "flv", "webm"];
    let mut out: Vec<(i64, VideoFile)> = vec![];
    for sub in ["Videos", "Downloads", "视频", "下载"] {
        let root = Path::new(&home).join(sub);
        if !root.exists() { continue; }
        if let Ok(rd) = fs::read_dir(&root) {
            for e in rd.flatten() {
                let p = e.path();
                if !p.is_file() { continue; }
                let ext = p.extension().and_then(|x| x.to_str()).unwrap_or("").to_lowercase();
                if !exts.contains(&ext.as_str()) { continue; }
                let name = p.file_name().unwrap_or_default().to_string_lossy().to_string();
                let size = fs::metadata(&p).map(|m| m.len()).unwrap_or(0);
                let mtime = fs::metadata(&p).and_then(|m| m.modified()).ok()
                    .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                    .map(|d| d.as_secs() as i64).unwrap_or(0);
                out.push((mtime, VideoFile {
                    name, path: s(&p), size_mb: size / 1024 / 1024,
                }));
            }
        }
    }
    out.sort_by(|a, b| b.0.cmp(&a.0));
    out.truncate(200);
    out.into_iter().map(|(_, v)| v).collect()
}

/// 导出配置备份。
pub fn config_export() -> Result<String, String> {
    let path = DesktopPaths::config_dir().join("backup/misatv-backup.json");
    store::export_bundle(&path)?;
    Ok(s(&path))
}

/// 导入配置备份。
pub fn config_import() -> Result<(), String> {
    let path = DesktopPaths::config_dir().join("backup/misatv-backup.json");
    store::import_bundle(&path)
}

/// 缓存文件数量（不删除，避免误伤登录态）。
pub fn cache_count() -> usize {
    let mut n = 0;
    for d in [DesktopPaths::spider_cache_dir(), DesktopPaths::payloads_dir()] {
        if let Ok(rd) = fs::read_dir(d) {
            n += rd.flatten().filter(|e| e.path().is_file()).count();
        }
    }
    n
}

// ---- 网盘 Cookie 存储（蜘蛛固定读取目录）----
fn drive_cookie_file(provider: &str) -> PathBuf {
    DesktopPaths::config_dir().join(format!("drive_{}.txt", provider.replace(|c: char| !c.is_ascii_alphanumeric(), "_")))
}

pub fn drive_cookie_get(provider: &str) -> String {
    fs::read_to_string(drive_cookie_file(provider)).unwrap_or_default()
}

pub fn drive_cookie_save(provider: &str, value: &str) -> Result<(), String> {
    fs::write(drive_cookie_file(provider), value).map_err(|e| e.to_string())
}

pub fn drive_cookie_remove(provider: &str) -> Result<(), String> {
    let p = drive_cookie_file(provider);
    if p.exists() { fs::remove_file(p).map_err(|e| e.to_string()) } else { Ok(()) }
}
