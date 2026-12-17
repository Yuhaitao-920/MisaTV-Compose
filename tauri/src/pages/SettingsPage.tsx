import { useState } from "react";
import { useApp } from "../state";
import { siteDisplayName } from "../api/types";
import { IClose } from "../components/Icon";

export default function SettingsPage() {
  const { sites, setSites, settings, setSettings, bridgeStatus, liveSources, setLiveSources, push } = useApp();
  const [tab, setTab] = useState<string>("播放");
  const tabs = ["播放", "站点", "直播", "外观", "高级", "关于"];

  return (
    <div className="page">
      <div className="page-title">设置</div>
      <div style={{ display: "flex", gap: 8, marginBottom: 20, flexWrap: "wrap" }}>
        {tabs.map((t) => <button key={t} className={tab === t ? "btn" : "btn-ghost"}
          style={{ padding: "6px 16px" }} onClick={() => setTab(t)}>{t}</button>)}
      </div>

      {tab === "播放" && (
        <div className="card" style={{ maxWidth: 620 }}>
          <label className="setting-row">
            <span>自动播放</span>
            <input type="checkbox" checked={settings.autoplay}
              onChange={(e) => setSettings({ ...settings, autoplay: e.target.checked })} />
          </label>
          <label className="setting-row">
            <span>弹幕</span>
            <input type="checkbox" checked={settings.danmaku}
              onChange={(e) => setSettings({ ...settings, danmaku: e.target.checked })} />
          </label>
          <label className="setting-row">
            <span>默认倍速</span>
            <select value={settings.speed} onChange={(e) => setSettings({ ...settings, speed: Number(e.target.value) })}>
              {[0.5, 0.75, 1, 1.25, 1.5, 2].map((s) => <option key={s} value={s}>{s}x</option>)}
            </select>
          </label>
          <label className="setting-row">
            <span>播放器路径（留空用内置）</span>
            <input className="input" style={{ width: 260 }} value={settings.playerPath}
              onChange={(e) => setSettings({ ...settings, playerPath: e.target.value })} placeholder="留空使用内置播放器" />
          </label>
        </div>
      )}

      {tab === "站点" && (
        <div className="card" style={{ maxWidth: 760 }}>
          <div style={{ display: "flex", alignItems: "center", marginBottom: 12 }}>
            <div style={{ flex: 1, fontSize: 15 }}>站点列表（{sites.length}）</div>
            <span className="tag">{bridgeStatus}</span>
          </div>
          {sites.length === 0 ? <div className="empty" style={{ padding: 20 }}>暂无站点</div> : (
            <div>
              {sites.map((s, i) => (
                <div key={s.key + i} style={{ display: "flex", alignItems: "center", gap: 10, padding: "10px 0", borderBottom: "1px solid var(--glass-border)" }}>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div>{siteDisplayName(s)}</div>
                    <div style={{ fontSize: 11, color: "var(--text-muted)", overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{s.api}</div>
                  </div>
                  <button className="btn-ghost" onClick={() => setSites(sites.filter((_, j) => j !== i))}><IClose size={14} /></button>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {tab === "直播" && (
        <div className="card" style={{ maxWidth: 760 }}>
          <label className="setting-row">
            <span>直播默认 UA</span>
            <input className="input" style={{ width: 320 }} value={settings.liveUa}
              onChange={(e) => setSettings({ ...settings, liveUa: e.target.value })} placeholder="留空用默认" />
          </label>
          <div style={{ marginTop: 12 }}>直播源：{liveSources.length} 个</div>
          {liveSources.map((l, i) => (
            <div key={i} style={{ display: "flex", alignItems: "center", gap: 10, padding: "8px 0" }}>
              <span style={{ flex: 1 }}>{l.name || l.url.slice(0, 40)}</span>
              <button className="btn-ghost" onClick={() => setLiveSources(liveSources.filter((_, j) => j !== i))}><IClose size={14} /></button>
            </div>
          ))}
        </div>
      )}

      {tab === "外观" && (
        <div className="card" style={{ maxWidth: 620 }}>
          <div style={{ color: "var(--text-muted)", lineHeight: 1.8 }}>
            当前为深色主题（对齐上游 MisaTV 配色）。<br />
            主色：金色 #E8B84B · 背景：深蓝黑 #0B0E14。
          </div>
        </div>
      )}

      {tab === "高级" && (
        <div className="card" style={{ maxWidth: 720 }}>
          {[
            { sub: "PlayerSettings", label: "播放设置", desc: "播放器 / UA / 字幕 token" },
            { sub: "Appearance", label: "外观设置", desc: "主题 / 布局" },
            { sub: "SiteManage", label: "站点管理", desc: `${sites.length} 个站点` },
            { sub: "History", label: "观看历史", desc: "播放记录" },
            { sub: "Favorites", label: "我的收藏", desc: "收藏列表" },
            { sub: "LiveUa", label: "直播 UA 规则", desc: "全局 User-Agent" },
            { sub: "Epg", label: "EPG 节目单", desc: "订阅地址" },
            { sub: "SkipSegments", label: "跳过片头片尾", desc: "秒数设置" },
            { sub: "TvBus", label: "TVBus 跨端", desc: "设备流转" },
            { sub: "BossKey", label: "老板键", desc: "快速隐藏" },
          ].map((x) => (
            <div key={x.sub} className="setting-row" style={{ cursor: "pointer" }}
              onClick={() => push({ kind: "settingsSub", sub: x.sub })}>
              <div>
                <div>{x.label}</div>
                <div style={{ fontSize: 11, color: "var(--text-muted)" }}>{x.desc}</div>
              </div>
              <span style={{ color: "var(--text-muted)" }}>›</span>
            </div>
          ))}
        </div>
      )}

      {tab === "关于" && (
        <div className="card" style={{ maxWidth: 620 }}>
          <div style={{ fontSize: 18, marginBottom: 10 }}>MisaTV Desktop · Tauri 2 版</div>
          <div style={{ color: "var(--text-muted)", lineHeight: 1.9 }}>
            对齐上游 MisaTV 的站点解析与播放体验。<br />
            前端 Tauri 2 + React，后端 Rust 直连 JVM 蜘蛛桥。<br />
            <span style={{ color: "var(--primary)" }}>Tauri 2 版 · 启动更快、包体更小</span>
          </div>
        </div>
      )}
    </div>
  );
}
