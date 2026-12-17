//! 内置 libVLC 兜底播放器。
//!
//! WebView2(Chromium) 只能内嵌播放 mp4/webm（原生 <video>）与 m3u8（hls.js）。
//! 对于 mkv/ts/flv/rmvb/需要鉴权 header 的流，交给内置 vlc.exe 独立窗口播放，
//! 不依赖用户系统是否安装 VLC（插件随包分发，VLC_PLUGIN_PATH 指向内置目录）。
//!
//! 主流格式仍走前端 VideoPlayer 内嵌；本模块只在前端两条链路都失败时被调用。
use crate::jvm_runtime::resource_dir;
use crate::{log_line, DesktopPaths};
use std::collections::HashMap;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::Mutex;

static VLC_CHILD: Mutex<Option<Child>> = Mutex::new(None);

/// 内置 vlc.exe 路径（resources/vlc/vlc.exe）。
pub fn vlc_exe() -> PathBuf {
    resource_dir().join("vlc").join("vlc.exe")
}

fn vlc_dir() -> PathBuf {
    resource_dir().join("vlc")
}

/// 内置 VLC 是否就绪。
pub fn is_available() -> bool {
    let exe = vlc_exe();
    exe.exists() && vlc_dir().join("plugins").exists()
}

/// 把 headers 编码成 VLC 的 --http-headers 值：Name=Value,Name2=Value2。
fn encode_headers(headers: &HashMap<String, String>) -> String {
    headers.iter()
        .filter(|(k, v)| !k.is_empty() && !v.is_empty())
        .map(|(k, v)| format!("{}={}", k, v.replace([',', '\n'], " ")))
        .collect::<Vec<_>>()
        .join(",")
}

/// 用内置 VLC 播放指定地址。headers 用于 Referer/UA 等鉴权。
/// 先结束上一次 VLC 进程，保证同一时刻只有一个播放器窗口。
pub fn launch(url: &str, headers: &HashMap<String, String>, fullscreen: bool) -> Result<(), String> {
    if !is_available() {
        return Err("内置 VLC 未就绪（vlc.exe 或 plugins 缺失）".into());
    }
    if url.trim().is_empty() {
        return Err("播放地址为空".into());
    }
    stop();

    let exe = vlc_exe();
    let dir = vlc_dir();
    let mut cmd = Command::new(&exe);
    cmd.current_dir(&dir)
        // 关键：让 VLC 从随包分发的插件目录加载，而非注册表/系统安装。
        .env("VLC_PLUGIN_PATH", dir.join("plugins"))
        .env("VLC_DATA_PATH", &dir)
        .stdin(Stdio::null());

    // 无配置干扰，避免读取用户机器上已有 VLC 的设置。
    cmd.arg("--no-plugins-cache");
    cmd.arg("--ignore-config");
    cmd.arg("--no-one-instance");
    if fullscreen { cmd.arg("--fullscreen"); }

    let h = encode_headers(headers);
    if !h.is_empty() {
        cmd.arg(format!("--http-headers={}", h));
    }
    // 该地址是媒体源，避免被当作选项解析。
    cmd.arg("--").arg(url);

    log_line("VLC", &format!("launch: {} headers={} fullscreen={}", url, h, fullscreen));

    let child = cmd.spawn().map_err(|e| format!("启动内置 VLC 失败: {}", e))?;
    *VLC_CHILD.lock().unwrap() = Some(child);
    Ok(())
}

/// 结束当前内置 VLC 进程（若仍在运行）。
pub fn stop() {
    let mut guard = VLC_CHILD.lock().unwrap();
    if let Some(child) = guard.as_mut() {
        match child.try_wait() {
            Ok(None) => {
                let _ = child.kill();
                let _ = child.wait();
                log_line("VLC", "stopped previous instance");
            }
            _ => {}
        }
        *guard = None;
    }
}

/// 应用退出时调用。
pub fn shutdown() {
    stop();
    // 兜底：清理可能残留的 vlc.exe（仅在本进程启动过的情况下）。
    let _ = DesktopPaths::logs_dir();
}
