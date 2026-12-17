//! HTTP 内容抓取：对齐 Kotlin 版 OkHttp 请求（自定义 UA/Referer/超时）。
use std::time::Duration;

pub fn fetch(url: &str, ua: &str, referer: &str, timeout_ms: u64) -> Result<String, String> {
    // ureq 2.x 的 set()/timeout() 消费 self 并返回新 Request，需链式调用。
    let req = ureq::get(url)
        .timeout(Duration::from_millis(timeout_ms));
    let req = if ua.is_empty() { req } else { req.set("User-Agent", ua) };
    let req = if referer.is_empty() { req } else { req.set("Referer", referer) };

    let resp = req.call().map_err(|e| match e {
        ureq::Error::Status(code, _) => format!("HTTP {}", code),
        other => other.to_string(),
    })?;
    resp.into_string().map_err(|e| e.to_string())
}
