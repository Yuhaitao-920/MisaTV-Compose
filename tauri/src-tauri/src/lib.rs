//! MisaTV Tauri 2 后端入口。对齐 Kotlin 桌面版的全部核心链路。
mod models;
mod paths;
mod jvm_runtime;
mod spider;
mod store;
mod live;
mod content;
mod vlc;
mod sys;

use models::*;
use spider::{SpiderBridge, BridgeReply};
use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};
use tauri::Manager;
use tauri_plugin_opener::OpenerExt;

/// 全局应用状态：桥（持有 AppHandle）+ jar 列表。
/// 用 OnceLock 惰性初始化：不依赖 Tauri setup 是否执行，首次 command 调用时创建。
struct AppState {
    bridge: SpiderBridge,
    jar_list: Arc<Mutex<String>>,
}

static APP_STATE: OnceLock<AppState> = OnceLock::new();

fn app_state(app: &tauri::AppHandle) -> &'static AppState {
    APP_STATE.get_or_init(|| {
        log_line("App", "MisaTV Tauri 2 启动（惰性初始化）");
        AppState {
            bridge: SpiderBridge::new(app.clone()),
            jar_list: Arc::new(Mutex::new(String::new())),
        }
    })
}

pub fn log_line(tag: &str, msg: &str) {
    let ts = local_time();
    eprintln!("[{}] [{}] {}", ts, tag, msg);
    let _ = std::fs::create_dir_all(DesktopPaths::logs_dir());
    let p = DesktopPaths::logs_dir().join(format!("log-{}.txt", &ts[..10]));
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(p) {
        use std::io::Write;
        let _ = writeln!(f, "[{}] [{}] {}", ts, tag, msg);
    }
}

fn local_time() -> String {
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs() as i64 + 8 * 3600;
    let days = secs.div_euclid(86400);
    let sod = secs.rem_euclid(86400);
    let (y, m, d) = civil_from_days(days);
    format!("{:04}-{:02}-{:02} {:02}:{:02}:{:02}", y, m, d,
        sod / 3600, (sod % 3600) / 60, sod % 60)
}

fn civil_from_days(z: i64) -> (i64, i64, i64) {
    let z = z + 719468;
    let era = if z >= 0 { z } else { z - 146096 } / 146097;
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (if m <= 2 { y + 1 } else { y }, m, d)
}

pub use paths::DesktopPaths;

// ============ Tauri commands ============

#[tauri::command]
fn app_greeting() -> String { "MisaTV Tauri 2".into() }

/// 初始化蜘蛛桥（启动 JVM）。前端首次进入首页时调用。
#[tauri::command]
fn spider_init(app: tauri::AppHandle, sites: Vec<Site>) -> Result<bool, String> {
    let state = app_state(&app);
    let jars = spider::collect_jar_list(&sites);
    *state.jar_list.lock().unwrap() = jars.clone();
    if state.bridge.is_alive() { return Ok(true); }
    state.bridge.start(&jars)?;
    Ok(true)
}

#[tauri::command]
fn spider_call(app: tauri::AppHandle, class_name: String, method: String,
               args: Vec<String>, timeout_ms: Option<u64>) -> Result<BridgeReply, String> {
    app_state(&app).bridge.call(&class_name, &method, &args, timeout_ms.unwrap_or(15_000))
}

#[tauri::command]
fn spider_ui_command(app: tauri::AppHandle, cmd: String, node: Option<String>,
                     text: Option<String>, checked: Option<bool>, which: Option<i32>,
                     dlg: Option<String>) -> Result<(), String> {
    app_state(&app).bridge.send_ui_command(&cmd, node.as_deref().unwrap_or(""),
        text.as_deref().unwrap_or(""), checked, which, dlg.as_deref().unwrap_or(""))
}

#[tauri::command]
fn spider_status(app: tauri::AppHandle) -> bool { app_state(&app).bridge.is_alive() }

#[tauri::command]
fn spider_shutdown(app: tauri::AppHandle) { app_state(&app).bridge.shutdown(); }

// ---- 站点/订阅/存储 ----
#[tauri::command] fn sites_load() -> Vec<Site> { store::load_sites() }
#[tauri::command] fn sites_save(sites: Vec<Site>) -> Result<(), String> { store::save_sites(&sites) }
#[tauri::command] fn live_sources_load() -> Vec<LiveSource> { store::load_live_sources() }
#[tauri::command] fn live_sources_save(v: Vec<LiveSource>) -> Result<(), String> { store::save_live_sources(&v) }
#[tauri::command] fn history_load() -> Vec<store::HistoryItem> { store::load_history() }
#[tauri::command] fn history_add(item: store::HistoryItem) -> Result<Vec<store::HistoryItem>, String> { store::add_history(item) }
#[tauri::command] fn history_save(v: Vec<store::HistoryItem>) -> Result<(), String> { store::save_history(&v) }
#[tauri::command] fn history_clear() -> Result<(), String> { store::clear_history() }
#[tauri::command] fn favorites_load() -> Vec<store::HistoryItem> { store::load_favorites() }
#[tauri::command] fn favorites_save(v: Vec<store::HistoryItem>) -> Result<(), String> { store::save_favorites(&v) }
#[tauri::command] fn settings_load() -> store::Settings { store::load_settings() }
#[tauri::command] fn settings_save(s: store::Settings) -> Result<(), String> { store::save_settings(&s) }

// ---- 内容解析 ----
#[tauri::command]
fn live_parse(raw: String, source_label: Option<String>, default_ua: Option<String>,
              default_referer: Option<String>) -> Vec<LiveChannel> {
    live::parse(&raw, source_label.as_deref().unwrap_or(""),
        default_ua.as_deref().unwrap_or(""), default_referer.as_deref().unwrap_or(""))
}

#[tauri::command]
fn content_fetch(url: String, ua: Option<String>, referer: Option<String>, timeout_ms: Option<u64>) -> Result<String, String> {
    content::fetch(&url, ua.as_deref().unwrap_or(""), referer.as_deref().unwrap_or(""), timeout_ms.unwrap_or(15_000))
}

// ---- 内置 libVLC 兜底 ----
/// 内置 VLC 是否就绪。
#[tauri::command]
fn vlc_available() -> bool { vlc::is_available() }

/// 用内置 VLC 播放特殊格式流。前端在内嵌 <video> 与 hls.js 均失败时调用。
#[tauri::command]
fn vlc_launch(url: String, headers: Option<HashMap<String, String>>, fullscreen: Option<bool>) -> Result<(), String> {
    vlc::launch(&url, &headers.unwrap_or_default(), fullscreen.unwrap_or(true))
}

/// 结束内置 VLC 播放。
#[tauri::command]
fn vlc_stop() { vlc::stop(); }

// ---- 系统能力（工具页 / 设置子页支撑）----
#[tauri::command] fn app_paths() -> sys::AppPaths { sys::app_paths() }
#[tauri::command] fn log_read() -> String { sys::log_read() }
#[tauri::command] fn scan_videos() -> Vec<sys::VideoFile> { sys::scan_videos() }
#[tauri::command] fn config_export() -> Result<String, String> { sys::config_export() }
#[tauri::command] fn config_import() -> Result<(), String> { sys::config_import() }
#[tauri::command] fn cache_count() -> usize { sys::cache_count() }
#[tauri::command] fn drive_cookie_get(provider: String) -> String { sys::drive_cookie_get(&provider) }
#[tauri::command] fn drive_cookie_save(provider: String, value: String) -> Result<(), String> { sys::drive_cookie_save(&provider, &value) }
#[tauri::command] fn drive_cookie_remove(provider: String) -> Result<(), String> { sys::drive_cookie_remove(&provider) }

/// 用系统默认程序打开链接/文件（外部播放器兜底、下载页、登录页）。
#[tauri::command]
fn open_external(app: tauri::AppHandle, target: String) -> Result<(), String> {
    app.opener().open_path(target, None::<&str>).map_err(|e| e.to_string())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            // 惰性初始化全局状态（不依赖 setup 是否被调用，command 内也会 get_or_init）。
            let _ = app_state(&app.handle());
            // 窗口关闭时回收内置 VLC 子进程，避免残留后台进程。
            if let Some(w) = app.get_webview_window("main") {
                w.on_window_event(|event| {
                    if let tauri::WindowEvent::Destroyed = event {
                        vlc::shutdown();
                    }
                });
            }
            log_line("App", "MisaTV Tauri 2 启动");
            Ok(())
        })
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_fs::init())
        .plugin(tauri_plugin_http::init())
        .invoke_handler(tauri::generate_handler![
            app_greeting,
            spider_init, spider_call, spider_ui_command, spider_status, spider_shutdown,
            sites_load, sites_save, live_sources_load, live_sources_save,
            history_load, history_add, history_save, history_clear, favorites_load, favorites_save,
            settings_load, settings_save,
            live_parse, content_fetch,
            vlc_available, vlc_launch, vlc_stop,
            app_paths, log_read, scan_videos, config_export, config_import, cache_count,
            drive_cookie_get, drive_cookie_save, drive_cookie_remove, open_external,
        ])
        .run(tauri::generate_context!())
        .expect("MisaTV Tauri 启动失败");
}
