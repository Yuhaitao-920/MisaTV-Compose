//! 路径管理：对齐 Kotlin 版 DesktopPaths.kt。
//! 便携模式：data 目录在 exe 同级；安装模式：回退到 %APPDATA%/MisaTV。
use std::fs;
use std::path::PathBuf;

static DATA_DIR: once_cell::sync::OnceCell<PathBuf> = once_cell::sync::OnceCell::new();

pub struct DesktopPaths;

impl DesktopPaths {
    pub fn exe_dir() -> PathBuf {
        std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|x| x.to_path_buf()))
            .unwrap_or_else(|| PathBuf::from("."))
    }

    fn resolve_data_dir() -> PathBuf {
        let portable = Self::exe_dir().join("data");
        if portable.parent().map(|p| p.exists()).unwrap_or(false) {
            return portable;
        }
        if let Ok(appdata) = std::env::var("APPDATA") {
            let d = PathBuf::from(appdata).join("MisaTV");
            return d;
        }
        portable
    }

    pub fn data_dir() -> PathBuf {
        let d = DATA_DIR.get_or_init(Self::resolve_data_dir).clone();
        let _ = fs::create_dir_all(&d);
        d
    }

    fn sub(name: &str) -> PathBuf {
        let d = Self::data_dir().join(name);
        let _ = fs::create_dir_all(&d);
        d
    }

    pub fn shims_dir() -> PathBuf { Self::sub("shims") }
    pub fn native_dir() -> PathBuf { Self::sub("native") }
    pub fn spider_cache_dir() -> PathBuf { Self::sub("spider_cache") }
    pub fn payloads_dir() -> PathBuf { Self::sub("payloads") }
    pub fn logs_dir() -> PathBuf { Self::sub("logs") }
    pub fn config_dir() -> PathBuf { Self::data_dir() }
}
