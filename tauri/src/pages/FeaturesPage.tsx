import { useState } from "react";
import { useApp } from "../state";
import { api } from "../api/bridge";
import type { Site, LiveSource } from "../api/types";
import { IClose, IFeatures } from "../components/Icon";

export default function FeaturesPage() {
  const { sites, setSites, liveSources, setLiveSources, push } = useApp();
  const [showImport, setShowImport] = useState(false);

  const tools = [
    { name: "导入源", desc: "订阅地址 / JSON", action: () => setShowImport(true) },
    { name: "本地媒体库", desc: "扫描本机视频", action: () => push({ kind: "tool", tool: "MediaLibrary" }) },
    { name: "下载任务", desc: "本地视频", action: () => push({ kind: "tool", tool: "Downloads" }) },
    { name: "同步 / 一起看", desc: "跨端同步", action: () => push({ kind: "tool", tool: "Sync" }) },
    { name: "一起看房间", desc: "邀请码", action: () => push({ kind: "tool", tool: "Party" }) },
    { name: "WebDAV 浏览", desc: "远程目录", action: () => push({ kind: "tool", tool: "DavBrowse" }) },
    { name: "网盘登录", desc: "Cookie / 扫码", action: () => push({ kind: "tool", tool: "DriveLogin" }) },
    { name: "订阅管理", desc: `${sites.length} 个站点`, action: () => push({ kind: "tool", tool: "Subscription" }) },
    { name: "内容过滤", desc: "屏蔽词", action: () => push({ kind: "tool", tool: "ContentFilter" }) },
    { name: "运行日志", desc: "排障日志", action: () => push({ kind: "tool", tool: "Logs" }) },
    { name: "分享推送", desc: "磁力 / 直链", action: () => push({ kind: "tool", tool: "SharePush" }) },
    { name: "配置管理", desc: "导入导出", action: () => push({ kind: "tool", tool: "Profiles" }) },
    { name: "网页嗅探", desc: "抓取真实地址", action: () => push({ kind: "tool", tool: "WebSniffer" }) },
    { name: "蜘蛛调试", desc: "站点 / 引擎", action: () => push({ kind: "tool", tool: "SpiderDebug" }) },
    { name: "关于", desc: "版本信息", action: () => push({ kind: "tool", tool: "About" }) },
  ];

  return (
    <div className="page">
      <div className="page-title">功能</div>
      <div className="grid" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(160px, 1fr))" }}>
        {tools.map((t) => (
          <div key={t.name} className="card vod-card" style={{ padding: 18 }} onClick={t.action}>
            <IFeatures size={24} color="var(--primary)" />
            <div style={{ marginTop: 12, fontSize: 15 }}>{t.name}</div>
            <div style={{ color: "var(--text-muted)", fontSize: 12, marginTop: 4 }}>{t.desc}</div>
          </div>
        ))}
      </div>

      {showImport && <ImportSheet onClose={() => setShowImport(false)}
        onSites={(s) => setSites(s)} onLive={(l) => setLiveSources(l)}
        sites={sites} liveSources={liveSources} />}
    </div>
  );
}

function ImportSheet({ onClose, onSites, onLive, sites, liveSources }: {
  onClose: () => void;
  onSites: (s: Site[]) => void;
  onLive: (l: LiveSource[]) => void;
  sites: Site[]; liveSources: LiveSource[];
}) {
  const [tab, setTab] = useState(0); // 0=订阅地址 1=粘贴JSON
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [json, setJson] = useState("");
  const [preview, setPreview] = useState(true);
  const [loading, setLoading] = useState(false);
  const [msg, setMsg] = useState("");

  const doImport = async () => {
    let raw = "";
    if (tab === 0) {
      if (!url.trim()) { setMsg("请输入订阅地址"); return; }
      setLoading(true);
      try { raw = await api.contentFetch(url.trim()); }
      catch (e) { setMsg("获取失败：" + String(e).slice(0, 80)); setLoading(false); return; }
    } else {
      raw = json.trim();
      if (!raw) { setMsg("请粘贴配置 JSON"); return; }
    }
    setLoading(true); setMsg("");
    try {
      const parsed = parseSubscription(raw);
      const newSites = parsed.sites;
      const newLive = parsed.live;
      if (preview && newSites.length) {
        setMsg(`解析到 ${newSites.length} 个站点、${newLive.length} 个直播源。再次点击「确认导入」落盘。`);
        setPreview(false); // 二次确认
        (window as Window & { __pendingImport?: { s: Site[]; l: LiveSource[] } }).__pendingImport = { s: newSites, l: newLive };
        setLoading(false);
        return;
      }
      const pending = (window as Window & { __pendingImport?: { s: Site[]; l: LiveSource[] } }).__pendingImport;
      const finalSites = pending?.s ?? newSites;
      const finalLive = pending?.l ?? newLive;
      if (finalSites.length) {
        const merged = mergeSites(sites, finalSites);
        onSites(merged);
      }
      if (finalLive.length) onLive([...liveSources, ...finalLive]);
      setMsg(`导入完成：${finalSites.length} 站点 / ${finalLive.length} 直播源`);
      setTimeout(onClose, 800);
    } catch (e) {
      setMsg("解析失败：" + String(e).slice(0, 100));
    } finally { setLoading(false); }
  };

  return (
    <div style={{ position: "fixed", inset: 0, background: "rgba(0,0,0,0.7)", zIndex: 200,
      display: "flex", alignItems: "center", justifyContent: "center" }} onClick={onClose}>
      <div className="card" style={{ width: 620, maxWidth: "92vw" }} onClick={(e) => e.stopPropagation()}>
        <div style={{ display: "flex", alignItems: "center", marginBottom: 18 }}>
          <div style={{ fontSize: 18, flex: 1 }}>导入源</div>
          <button className="btn-ghost" onClick={onClose}><IClose size={16} /></button>
        </div>

        <label style={{ fontSize: 12, color: "var(--text-muted)" }}>配置名称（可选）</label>
        <input className="input" style={{ margin: "6px 0 14px" }} value={name}
          onChange={(e) => setName(e.target.value)} placeholder="例如：我的订阅" />

        <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 14 }}>
          <input type="checkbox" checked={preview} onChange={(e) => setPreview(e.target.checked)} />
          <span style={{ fontSize: 13 }}>导入前预览变更</span>
        </div>

        <div style={{ display: "flex", gap: 8, marginBottom: 14 }}>
          <button className={tab === 0 ? "btn" : "btn-ghost"} style={{ flex: 1 }} onClick={() => setTab(0)}>订阅地址</button>
          <button className={tab === 1 ? "btn" : "btn-ghost"} style={{ flex: 1 }} onClick={() => setTab(1)}>粘贴 JSON</button>
        </div>

        {tab === 0 ? (
          <input className="input" value={url} onChange={(e) => setUrl(e.target.value)}
            placeholder="https://example.com/tvbox.json 或直播源 .m3u/.txt" />
        ) : (
          <textarea className="input" style={{ minHeight: 140, resize: "vertical" }} value={json}
            onChange={(e) => setJson(e.target.value)} placeholder="在此粘贴 TVBox 配置 JSON" />
        )}

        <div style={{ fontSize: 11, color: "var(--text-muted)", marginTop: 10, lineHeight: 1.6 }}>
          导入时会按订阅地址解析 ./ 与 ../ 相对资源路径；配置仅保存在本机。
        </div>

        {msg && <div style={{ marginTop: 12, fontSize: 13, color: msg.includes("失败") ? "var(--live)" : "var(--primary)" }}>{msg}</div>}

        <div style={{ display: "flex", gap: 10, marginTop: 20 }}>
          <button className="btn" style={{ flex: 1 }} disabled={loading} onClick={doImport}>
            {loading ? "正在导入…" : (preview ? "开始导入" : "确认导入")}
          </button>
          <button className="btn-ghost" onClick={onClose}>取消</button>
        </div>
      </div>
    </div>
  );
}

function parseSubscription(raw: string): { sites: Site[]; live: LiveSource[] } {
  const s = raw.trim().replace(/^\u{feff}/u, "");
  const sites: Site[] = [];
  const live: LiveSource[] = [];

  if (s.startsWith("{") || s.startsWith("[")) {
    const o = JSON.parse(s);
    const arr = Array.isArray(o) ? o : (o.sites || o.list || o.site || o.sources || []);
    for (const it of arr) {
      if (!it || typeof it !== "object") continue;
      if (it.api && (it.key || it.name)) {
        sites.push({ key: String(it.key || ""), name: String(it.name || ""), api: String(it.api || ""),
          ext: it.ext ?? "", searchable: Number(it.searchable ?? 1), jar: String(it.jar || ""), spider: String(it.spider || "") });
      }
    }
    if (o.live && Array.isArray(o.live)) {
      for (const l of o.live) live.push({ name: String(l.name || ""), url: String(l.url || ""), api: String(l.api || ""), ua: String(l.ua || ""), epg: String(l.epg || ""), logo: String(l.logo || "") });
    }
  } else if (s.includes("#EXTINF") || s.includes(",") || s.includes("#")) {
    // 简单当直播 TXT 处理：整段作为一个直播源
    live.push({ name: "导入的直播", url: s, api: "", ua: "", epg: "", logo: "" });
  }
  return { sites, live };
}

function mergeSites(existing: Site[], incoming: Site[]): Site[] {
  const byKey = new Map(existing.map((s, i) => [s.key, { s, i }]));
  const out = [...existing];
  for (const s of incoming) {
    const hit = byKey.get(s.key);
    if (hit) out[hit.i] = s; else out.push(s);
  }
  return out;
}
