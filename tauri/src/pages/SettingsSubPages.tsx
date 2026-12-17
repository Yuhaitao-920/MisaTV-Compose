// 设置子页全集（对齐 Compose SettingsSubPage / ToolPages.kt）。
import { useState } from "react";
import { useApp } from "../state";
import type { HistoryItem } from "../api/types";
import { SubPageScaffold } from "./ToolPages";
import { IClose } from "../components/Icon";

export const SUB_TITLES: Record<string, string> = {
  PlayerSettings: "播放设置",
  Appearance: "外观设置",
  SiteList: "站点列表",
  SiteManage: "站点管理",
  History: "观看历史",
  Favorites: "我的收藏",
  LiveUa: "直播 UA 规则",
  Epg: "EPG 节目单",
  SkipSegments: "跳过片头片尾",
  TvBus: "TVBus 跨端",
  BossKey: "老板键",
};

export function SettingsSubPage({ sub }: { sub: string }) {
  const { pop } = useApp();
  const body = (() => {
    switch (sub) {
      case "History": return <HistoryView />;
      case "Favorites": return <FavoritesView />;
      case "PlayerSettings": return <PlayerSettings />;
      case "Appearance": return <Appearance />;
      case "SiteList":
      case "SiteManage": return <SiteManage />;
      case "LiveUa": return <LiveUa />;
      case "Epg": return <Epg />;
      case "SkipSegments": return <SkipSegments />;
      case "TvBus": return <TvBus />;
      case "BossKey": return <BossKey />;
      default: return <div className="empty">未知设置页：{sub}</div>;
    }
  })();
  return <SubPageScaffold title={SUB_TITLES[sub] || sub} onBack={pop}>{body}</SubPageScaffold>;
}

function InfoCard({ title, body }: { title: string; body: string }) {
  return (
    <div className="card" style={{ margin: "8px 0", padding: "12px 14px" }}>
      <div style={{ color: "var(--primary)", fontSize: 13, fontWeight: 600 }}>{title}</div>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginTop: 4, lineHeight: 1.6 }}>{body}</div>
    </div>
  );
}

function HistoryList({ items, onRemove, onClear }: {
  items: HistoryItem[]; onRemove: (k: string) => void; onClear: () => void;
}) {
  if (!items.length) return <div className="empty">暂无记录</div>;
  return (
    <div>
      {items.map((h, i) => (
        <div key={h.key + i} className="card" style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 8, padding: "10px 12px" }}>
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ fontSize: 14, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{h.title}</div>
            <div style={{ fontSize: 11, color: "var(--text-muted)" }}>{h.site}</div>
          </div>
          <button className="btn-ghost" onClick={() => onRemove(h.key)}><IClose size={14} /></button>
        </div>
      ))}
      <button className="btn" style={{ marginTop: 12 }} onClick={onClear}>清空历史</button>
    </div>
  );
}

function HistoryView() {
  const { history, setHistory, clearHistory } = useApp();
  return <HistoryList items={history}
    onRemove={(key) => setHistory(history.filter((x) => x.key !== key))}
    onClear={clearHistory} />;
}

function FavoritesView() {
  const { favorites, setFavorites } = useApp();
  return <HistoryList items={favorites}
    onRemove={(key) => setFavorites(favorites.filter((f) => f.key !== key))}
    onClear={() => setFavorites([])} />;
}

function PlayerSettings() {
  const { settings, setSettings } = useApp();
  const [path, setPath] = useState(settings.playerPath);
  const [ua, setUa] = useState(settings.liveUaGlobal || "");
  const [token, setToken] = useState(settings.assrtToken || "");
  const [saved, setSaved] = useState(false);
  return (
    <div style={{ maxWidth: 720 }}>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 8 }}>自定义播放器路径（留空用内置）</div>
      <input className="input" style={{ marginBottom: 16 }} value={path} onChange={(e) => setPath(e.target.value)} placeholder="播放器 exe 路径" />
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 8 }}>直播全局 UA</div>
      <input className="input" style={{ marginBottom: 16 }} value={ua} onChange={(e) => setUa(e.target.value)} placeholder="User-Agent" />
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 8 }}>外挂字幕 token（assrt，可选）</div>
      <input className="input" value={token} onChange={(e) => setToken(e.target.value)} placeholder="assrt token" />
      <button className="btn" style={{ marginTop: 12 }} onClick={() => {
        setSettings({ ...settings, playerPath: path, liveUaGlobal: ua, assrtToken: token }); setSaved(true);
      }}>保存</button>
      {saved && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>已保存</div>}
    </div>
  );
}

function Appearance() {
  const { settings, setSettings } = useApp();
  return (
    <div style={{ maxWidth: 720 }}>
      <InfoCard title="主题" body="深色玻璃主题（对齐上游桌面版）。" />
      <InfoCard title="字体" body="系统默认字体。" />
      <InfoCard title="布局" body="主导航 6 Tab + 页面栈，支持二/三/四级页面返回。" />
      <label className="setting-row" style={{ maxWidth: 400 }}>
        <span>紧凑模式</span>
        <input type="checkbox" checked={settings.theme === "compact"}
          onChange={(e) => setSettings({ ...settings, theme: e.target.checked ? "compact" : "dark" })} />
      </label>
    </div>
  );
}

function SiteManage() {
  const { sites, setSites } = useApp();
  return (
    <div style={{ maxWidth: 760 }}>
      <div style={{ fontSize: 15, fontWeight: 600, marginBottom: 12 }}>站点列表（{sites.length}）</div>
      {!sites.length ? <div className="empty">暂无站点</div> : sites.map((s, i) => (
        <div key={s.key + i} className="card" style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 8 }}>
          <div style={{ flex: 1, minWidth: 0 }}>
            <div>{s.name || s.key}</div>
            <div style={{ fontSize: 11, color: "var(--text-muted)", overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{s.api}</div>
          </div>
          <button className="btn-ghost" onClick={() => setSites(sites.filter((_, j) => j !== i))}><IClose size={14} /></button>
        </div>
      ))}
    </div>
  );
}

function LiveUa() {
  const { settings, setSettings } = useApp();
  const [ua, setUa] = useState(settings.liveUaGlobal || "");
  const [saved, setSaved] = useState(false);
  return (
    <div style={{ maxWidth: 720 }}>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 12 }}>为所有直播频道统一设置 User-Agent（逐频道 UA 优先）。</div>
      <textarea className="input" style={{ minHeight: 80 }} value={ua} onChange={(e) => setUa(e.target.value)} placeholder="全局 UA" />
      <button className="btn" style={{ marginTop: 12 }} onClick={() => { setSettings({ ...settings, liveUaGlobal: ua }); setSaved(true); }}>保存</button>
      {saved && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>已保存</div>}
    </div>
  );
}

function Epg() {
  const { settings, setSettings } = useApp();
  const [url, setUrl] = useState(settings.epgUrl || "");
  const [saved, setSaved] = useState(false);
  return (
    <div style={{ maxWidth: 720 }}>
      <InfoCard title="EPG 节目单" body="填写 EPG 订阅地址（XMLTV / JSON），直播播放页可读取当日节目。" />
      <input className="input" value={url} onChange={(e) => setUrl(e.target.value)} placeholder="EPG 地址" />
      <button className="btn" style={{ marginTop: 12 }} onClick={() => { setSettings({ ...settings, epgUrl: url }); setSaved(true); }}>保存</button>
      {saved && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>已保存</div>}
    </div>
  );
}

function SkipSegments() {
  const { settings, setSettings } = useApp();
  const [intro, setIntro] = useState(String(settings.skipIntro ?? 0));
  const [outro, setOutro] = useState(String(settings.skipOutro ?? 0));
  const [saved, setSaved] = useState(false);
  return (
    <div style={{ maxWidth: 720 }}>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 12 }}>播放时自动跳过片头/片尾的秒数；0 表示不跳过。</div>
      <label className="setting-row"><span>跳过片头（秒）</span><input className="input" style={{ width: 140 }} value={intro} onChange={(e) => setIntro(e.target.value)} /></label>
      <label className="setting-row"><span>跳过片尾（秒）</span><input className="input" style={{ width: 140 }} value={outro} onChange={(e) => setOutro(e.target.value)} /></label>
      <button className="btn" style={{ marginTop: 12 }} onClick={() => {
        setSettings({ ...settings, skipIntro: Number(intro) || 0, skipOutro: Number(outro) || 0 }); setSaved(true);
      }}>保存</button>
      {saved && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>已保存</div>}
    </div>
  );
}

function TvBus() {
  const { settings, setSettings } = useApp();
  const [url, setUrl] = useState(settings.roomUrl || "");
  return (
    <div style={{ maxWidth: 720 }}>
      <InfoCard title="TVBus 跨端" body="设备流转接收服务；填写接收端地址后可在同网段同步播放。" />
      <InfoCard title="接收端口" body="默认监听同网段 HTTP；接收端需运行上游同步服务。" />
      <input className="input" value={url} onChange={(e) => setUrl(e.target.value)} placeholder="接收端地址" />
      <button className="btn" style={{ marginTop: 12 }} onClick={() => setSettings({ ...settings, roomUrl: url })}>保存</button>
    </div>
  );
}

function BossKey() {
  return (
    <div style={{ maxWidth: 720 }}>
      <InfoCard title="说明" body="老板键用于快速隐藏播放窗口（桌面版可最小化窗口实现）。" />
      <div style={{ color: "var(--text-muted)", fontSize: 12 }}>在播放时最小化窗口即可快速隐藏。</div>
    </div>
  );
}
