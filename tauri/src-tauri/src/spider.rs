//! SpiderHost JVM 桥：stdin/stdout JSON-RPC，1:1 复刻 Kotlin 版 SpiderHostBridge。
//! 协议：→ {"id":"r1","className":"...","method":"home","args":["ext"]}
//!       ← {"id":"r1","ok":true,"data":"<json串>","pp":<代理端口>}
//!       主动事件：{"ev":"dialogShown",...} / {"ev":"dialogDismissed","id":...}
use crate::{jvm_runtime as jr, DesktopPaths};
use tauri::Emitter;
use serde::Serialize;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Write};
use std::process::{Child, ChildStdin, Command, Stdio};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;

#[derive(Debug, Clone, Serialize)]
pub struct BridgeReply {
    pub ok: bool,
    pub data: String,
    #[serde(default)]
    pub pp: i32,
}

/// 对话框事件（推给前端渲染二维码/配置框）。
#[derive(Debug, Clone, Serialize)]
pub struct DialogEvent {
    pub ev: String,
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub image: String,
    #[serde(default)]
    pub tree: Option<Value>,
}

pub struct SpiderBridge {
    child: Arc<Mutex<Option<Child>>>,
    stdin: Arc<Mutex<Option<ChildStdin>>>,
    pending: Arc<Mutex<HashMap<String, Sender<BridgeReply>>>>,
    event_tx: Arc<Mutex<Option<Sender<DialogEvent>>>>,
    alive: Arc<Mutex<bool>>,
    seq: AtomicU64,
    app_handle: tauri::AppHandle,
}

impl SpiderBridge {
    pub fn new(app: tauri::AppHandle) -> Self {
        Self {
            child: Arc::new(Mutex::new(None)),
            stdin: Arc::new(Mutex::new(None)),
            pending: Arc::new(Mutex::new(HashMap::new())),
            event_tx: Arc::new(Mutex::new(None)),
            alive: Arc::new(Mutex::new(false)),
            seq: AtomicU64::new(0),
            app_handle: app,
        }
    }

    fn log(&self, tag: &str, msg: &str) {
        crate::log_line(tag, msg);
    }

    /// 启动常驻 JVM（--serve 模式），幂等。
    pub fn start(&self, jar_list: &str) -> Result<(), String> {
        if *self.alive.lock().unwrap() { return Ok(()); }

        let java = jr::find_java()?;
        jr::prepare_shims()?;
        jr::prepare_native()?;
        let cp = jr::build_classpath()?;

        let mut cmd = Command::new(&java);
        cmd.args(jr::jvm_common_args())
            .arg("-Xmx1024m")
            .args(jr::native_props(&java))
            .arg("-cp").arg(&cp)
            .arg("SpiderHost")
            .arg("--serve").arg(jar_list)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());

        self.log("Bridge", &format!("启动 JVM: {} --serve {} jars", java.display(),
            jar_list.split(',').count()));

        let mut child = cmd.spawn().map_err(|e| format!("启动 JVM 失败: {}", e))?;
        let stdin = child.stdin.take().ok_or("无法取得 JVM stdin")?;
        let stdout = child.stdout.take().ok_or("无法取得 JVM stdout")?;
        let stderr = child.stderr.take();

        *self.stdin.lock().unwrap() = Some(stdin);
        *self.child.lock().unwrap() = Some(child);
        *self.alive.lock().unwrap() = true;

        // stderr 消费线程（防止管道写满卡死 JVM）。
        if let Some(err) = stderr {
            std::thread::spawn(move || {
                let r = BufReader::new(err);
                for line in r.lines().flatten() {
                    if line.contains("Exception") || line.contains("ERROR") ||
                       line.contains("错误") || line.contains("[native-bridge]") ||
                       line.contains("[ShellShim]") || line.contains("[Init]") {
                        crate::log_line("JvmStderr", &line.chars().take(400).collect::<String>());
                    }
                }
            });
        }

        // stdout 读线程：解析信封，按 id 找回 pending。
        let pending = self.pending.clone();
        let event_tx = self.event_tx.clone();
        let alive = self.alive.clone();
        let app = self.app_handle.clone();
        std::thread::spawn(move || {
            let r = BufReader::new(stdout);
            for line in r.lines().flatten() {
                let t = line.trim();
                if t.is_empty() { continue; }
                if let Ok(v) = serde_json::from_str::<Value>(t) {
                    if v.get("ev").is_some() {
                        // 主动事件：推给前端。
                        let ev = v.get("ev").and_then(|x| x.as_str()).unwrap_or("").to_string();
                        if ev == "dialogShown" || ev == "dialogDismissed" {
                            if let Some(tx) = event_tx.lock().unwrap().as_ref() {
                                let _ = tx.send(DialogEvent {
                                    ev,
                                    id: v.get("id").and_then(|x| x.as_str()).unwrap_or("").to_string(),
                                    image: v.get("image").and_then(|x| x.as_str()).unwrap_or("").to_string(),
                                    tree: v.get("tree").cloned(),
                                });
                            }
                            // 通过 Tauri event 发给前端。
                            let _ = app.emit("spider-dialog", v);
                        }
                        continue;
                    }
                    let id = v.get("id").and_then(|x| x.as_str()).unwrap_or("");
                    if id.is_empty() { continue; }
                    let reply = BridgeReply {
                        ok: v.get("ok").and_then(|x| x.as_bool()).unwrap_or(false),
                        data: v.get("data").and_then(|x| x.as_str()).unwrap_or("").to_string(),
                        pp: v.get("pp").and_then(|x| x.as_i64()).unwrap_or(0) as i32,
                    };
                    if let Some(tx) = pending.lock().unwrap().remove(id) {
                        let _ = tx.send(reply);
                    }
                }
            }
            *alive.lock().unwrap() = false;
            // 进程退出：所有 pending 收到失败。
            if let Ok(map) = pending.lock() {
                for (_, tx) in map.iter() {
                    let _ = tx.send(BridgeReply { ok: false, data: "JVM 进程已退出".into(), pp: 0 });
                }
            }
            crate::log_line("Bridge", "JVM 进程退出");
        });

        // 预热探针（ping）：必须校验 ok，否则 JVM 启动即崩时会被误判为就绪，
        // 前端随后调用才报误导性的「JVM 桥未启动」。
        let ping = self.call("", "__ping__", &[], 20_000)?;
        self.log("Bridge", &format!("ping ok={}", ping.ok));
        if !ping.ok {
            let reason = if ping.data.is_empty() { "JVM 启动探测失败".into() } else { ping.data.clone() };
            *self.alive.lock().unwrap() = false;
            return Err(reason);
        }
        Ok(())
    }

    /// 订阅对话框事件。
    pub fn subscribe_events(&self) -> std::sync::mpsc::Receiver<DialogEvent> {
        let (tx, rx) = channel();
        *self.event_tx.lock().unwrap() = Some(tx);
        rx
    }

    fn write_line(&self, req: &str) -> Result<(), String> {
        if !*self.alive.lock().unwrap() { return Err("JVM 桥未启动".into()); }
        let mut guard = self.stdin.lock().unwrap();
        let stdin = guard.as_mut().ok_or("stdin 已关闭")?;
        stdin.write_all(req.as_bytes()).and_then(|_| stdin.flush())
            .map_err(|e| format!("写入 JVM stdin 失败: {}", e))
    }

    /// 一次 RPC 调用并等待应答。
    pub fn call(&self, class_name: &str, method: &str, args: &[String], timeout_ms: u64) -> Result<BridgeReply, String> {
        if !*self.alive.lock().unwrap() { return Err("JVM 桥未启动".into()); }
        let id = format!("r{}", self.seq.fetch_add(1, Ordering::SeqCst) + 1);
        let (tx, rx) = channel();
        self.pending.lock().unwrap().insert(id.clone(), tx);

        let mut args_json = Vec::with_capacity(args.len());
        for a in args { args_json.push(json!(a)); }
        let req = json!({
            "id": id,
            "className": class_name,
            "method": method,
            "args": args_json,
        }).to_string();
        let result = self.write_line(&(req + "\n"));
        if let Err(e) = result {
            self.pending.lock().unwrap().remove(&id);
            return Err(e);
        }
        match rx.recv_timeout(Duration::from_millis(timeout_ms)) {
            Ok(reply) => Ok(reply),
            Err(_) => {
                self.pending.lock().unwrap().remove(&id);
                Err(format!("调用超时: {}", method))
            }
        }
    }

    /// 回传 UI 命令（无应答）。
    pub fn send_ui_command(&self, cmd: &str, node: &str, text: &str,
                           checked: Option<bool>, which: Option<i32>, dlg: &str) -> Result<(), String> {
        let mut m = serde_json::Map::new();
        m.insert("cmd".into(), json!(cmd));
        if !node.is_empty() { m.insert("node".into(), json!(node)); }
        if cmd == "input" { m.insert("text".into(), json!(text)); }
        if let Some(c) = checked { m.insert("checked".into(), json!(c)); }
        if let Some(w) = which { m.insert("which".into(), json!(w)); }
        if !dlg.is_empty() { m.insert("dlg".into(), json!(dlg)); }
        self.write_line(&(Value::Object(m).to_string() + "\n"))
    }

    pub fn is_alive(&self) -> bool {
        *self.alive.lock().unwrap() &&
        self.child.lock().unwrap().as_mut().map(|c| c.try_wait().ok().flatten().is_none()).unwrap_or(false)
    }

    pub fn shutdown(&self) {
        if let Ok(mut g) = self.stdin.lock() {
            if let Some(s) = g.as_mut() {
                let _ = s.write_all(b"quit\n");
                let _ = s.flush();
            }
        }
        if let Ok(mut c) = self.child.lock() {
            if let Some(ch) = c.as_mut() {
                let _ = ch.wait();
            }
            *c = None;
        }
        *self.alive.lock().unwrap() = false;
    }
}

/// 把 jar_list 从订阅的 spider 字段或站点 jar 汇总。
pub fn collect_jar_list(sites: &[crate::models::Site]) -> String {
    let mut jars = Vec::new();
    for s in sites {
        if !s.jar.is_empty() {
            for part in s.jar.split([',', ';']) {
                let p = part.trim();
                if !p.is_empty() && !jars.contains(&p.to_string()) { jars.push(p.to_string()); }
            }
        }
    }
    jars.join(",")
}

#[allow(dead_code)]
fn _paths_ref() -> PathBuf { DesktopPaths::data_dir() }
use std::path::PathBuf;
