//! 直播订阅解析：JSON / M3U / TXT 自动判别，对齐 Kotlin LiveData.kt。
use crate::models::LiveChannel;
use serde_json::Value;

pub fn parse(raw: &str, source_label: &str, default_ua: &str, default_referer: &str) -> Vec<LiveChannel> {
    let s = raw.trim().trim_start_matches('\u{feff}');
    if s.is_empty() { return vec![]; }

    let upper = s.to_uppercase();
    // 直接播放列表（单个流）不在这里处理，由前端判断 isDirectPlaylist。
    let mut out = if upper.contains("#EXT-X-TARGETDURATION") || upper.contains("#EXT-X-STREAM-INF") {
        vec![LiveChannel { name: "直播".into(), url: s.to_string(), group: "默认".into(), ..Default::default() }]
    } else if s.starts_with('[') || s.starts_with('{') {
        parse_json(s)
    } else if upper.contains("#EXTINF") || upper.starts_with("#EXTM3U") {
        parse_m3u(s)
    } else {
        parse_txt(s)
    };

    for ch in &mut out {
        if !default_ua.is_empty() && ch.ua.is_empty() { ch.ua = default_ua.to_string(); }
        if !default_referer.is_empty() && ch.referer.is_empty() { ch.referer = default_referer.to_string(); }
        if !source_label.is_empty() && !ch.group.starts_with(source_label) {
            ch.group = format!("{} · {}", source_label, ch.group);
        }
    }
    out
}

fn sval(v: Option<&Value>) -> String {
    match v {
        Some(Value::String(x)) => x.trim().to_string(),
        Some(Value::Number(x)) => x.to_string(),
        _ => String::new(),
    }
}

fn header_map(v: Option<&Value>) -> std::collections::HashMap<String, String> {
    let mut m = std::collections::HashMap::new();
    if let Some(Value::Object(o)) = v {
        for (k, val) in o {
            let s = sval(Some(val));
            if !s.is_empty() { m.insert(k.clone(), s); }
        }
    } else if let Some(Value::String(st)) = v {
        if let Ok(o) = serde_json::from_str::<Value>(st) {
            if let Some(ob) = o.as_object() {
                for (k, val) in ob {
                    let s = sval(Some(val));
                    if !s.is_empty() { m.insert(k.clone(), s); }
                }
            }
        }
    }
    m
}

fn parse_json(s: &str) -> Vec<LiveChannel> {
    let Ok(root) = serde_json::from_str::<Value>(s) else { return vec![]; };
    let arr: Vec<Value> = if let Some(a) = root.get("channels").and_then(|v| v.as_array()) {
        a.clone()
    } else if let Some(a) = root.get("list").and_then(|v| v.as_array()) {
        a.clone()
    } else if let Some(a) = root.as_array() {
        a.clone()
    } else {
        vec![]
    };
    let mut out = Vec::new();
    for item in arr {
        let name = sval(item.get("name")).or_else_if_empty(sval(item.get("title")));
        let url = sval(item.get("url")).or_else_if_empty(sval(item.get("played")));
        if url.is_empty() { continue; }
        let group = sval(item.get("group")).or_else_if_empty("默认".into());
        out.push(LiveChannel {
            name: if name.is_empty() { "直播".into() } else { name },
            url,
            group,
            logo: sval(item.get("logo")),
            epg: sval(item.get("epg")),
            ua: sval(item.get("ua")),
            referer: sval(item.get("referer")),
            header: header_map(item.get("header")),
        });
    }
    out
}

trait OrElseIfEmpty { fn or_else_if_empty(self, other: String) -> String; }
impl OrElseIfEmpty for String {
    fn or_else_if_empty(self, other: String) -> String { if self.is_empty() { other } else { self } }
}

fn parse_m3u(s: &str) -> Vec<LiveChannel> {
    let mut out = Vec::new();
    let mut pending_name = String::new();
    let mut pending_group = String::new();
    let mut pending_logo = String::new();
    for line in s.lines() {
        let l = line.trim();
        if l.starts_with("#EXTINF") {
            // #EXTINF:-1 tvg-id="" tvg-name="xxx" tvg-logo="http://..." group-title="xx",显示名
            let (attrs, disp) = l.split_once(',').unwrap_or((l, ""));
            pending_name = extract_attr(attrs, "tvg-name").or_else_if_empty(disp.trim().to_string());
            pending_logo = extract_attr(attrs, "tvg-logo");
            pending_group = extract_attr(attrs, "group-title").or_else_if_empty("默认".into());
        } else if !l.is_empty() && !l.starts_with('#') {
            out.push(LiveChannel {
                name: pending_name.clone(),
                url: l.to_string(),
                group: pending_group.clone(),
                logo: pending_logo.clone(),
                ..Default::default()
            });
            pending_name.clear(); pending_group.clear(); pending_logo.clear();
        }
    }
    out
}

fn extract_attr(s: &str, key: &str) -> String {
    // 匹配 key="value" 或 key='value'
    for q in ['"', '\''] {
        let pat = format!("{}={}", key, q);
        if let Some(i) = s.find(&pat) {
            let rest = &s[i + pat.len()..];
            if let Some(j) = rest.find(q) { return rest[..j].to_string(); }
        }
    }
    String::new()
}

fn parse_txt(s: &str) -> Vec<LiveChannel> {
    let mut out = Vec::new();
    for line in s.lines() {
        let l = line.trim();
        if l.is_empty() || l.starts_with('#') { continue; }
        // 常见格式：名称,URL  或  名称#URL
        let parts: Vec<&str> = if l.contains(',') {
            l.splitn(2, ',').collect()
        } else if l.contains('#') {
            l.splitn(2, '#').collect()
        } else { continue };
        if parts.len() == 2 {
            let name = parts[0].trim().to_string();
            let url = parts[1].trim().to_string();
            if !url.is_empty() {
                out.push(LiveChannel { name, url, group: "默认".into(), ..Default::default() });
            }
        }
    }
    out
}

pub fn is_direct_playlist(raw: &str) -> bool {
    let u = raw.to_uppercase();
    u.contains("#EXT-X-TARGETDURATION") || u.contains("#EXT-X-MEDIA-SEQUENCE") || u.contains("#EXT-X-STREAM-INF")
}
