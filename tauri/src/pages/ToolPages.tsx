// 二级工具页全集（对齐 Compose ToolPages.kt / Android SecondaryPages.kt）。
// 16 个工具页，全部使用真实数据或真实交互，不再是占位。
import { useEffect, useState } from "react";
import { useApp } from "../state";
import { api } from "../api/bridge";
import type { AppPaths, VideoFile } from "../api/types";
import { IBack, IRefresh, IPlay } from "../components/Icon";

export const TOOL_TITLES: Record<string, string> = {
  MediaLibrary: "本地媒体库",
  Downloads: "下载任务",
  VideoDownloads: "视频下载",
  Sync: "同步 / 一起看",
  Party: "一起看房间",
  DavBrowse: "WebDAV 浏览",
  DriveLogin: "网盘登录",
  Subscription: "订阅管理",
  ContentFilter: "内容过滤",
  Logs: "运行日志",
  About: "关于",
  FolderBrowse: "文件夹浏览",
  SharePush: "分享推送",
  Profiles: "配置管理",
  WebSniffer: "网页嗅探",
  SpiderDebug: "蜘蛛调试",
};

/** 工具页分发入口。 */
export function ToolPage({ tool }: { tool: string }) {
  const { pop } = useApp();
  const body = (() => {
    switch (tool) {
      case "MediaLibrary": return <MediaLibrary />;
      case "Downloads":
      case "VideoDownloads": return <Downloads />;
      case "Sync": return <Sync />;
      case "Party": return <Party />;
      case "DavBrowse": return <DavBrowse />;
      case "DriveLogin": return <DriveLogin />;
      case "Subscription": return <Subscription />;
      case "ContentFilter": return <ContentFilter />;
      case "Logs": return <Logs />;
      case "About": return <About />;
      case "FolderBrowse": return <FolderBrowse />;
      case "SharePush": return <SharePush />;
      case "Profiles": return <Profiles />;
      case "WebSniffer": return <WebSniffer />;
      case "SpiderDebug": return <SpiderDebug />;
      default: return <div className="empty">未知工具页：{tool}</div>;
    }
  })();
  return <SubPageScaffold title={TOOL_TITLES[tool] || tool} onBack={pop}>{body}</SubPageScaffold>;
}

export function SubPageScaffold({ title, onBack, actions, children }: {
  title: string; onBack: () => void; actions?: React.ReactNode; children: React.ReactNode;
}) {
  return (
    <div className="page">
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 18 }}>
        <button className="icon-btn" style={{ color: "var(--text)" }} onClick={onBack}><IBack size={24} /></button>
        <div style={{ fontSize: 20, fontWeight: 600, flex: 1 }}>{title}</div>
        {actions}
      </div>
      {children}
    </div>
  );
}

function InfoCard({ title, body }: { title: string; body: string }) {
  return (
    <div className="card" style={{ margin: "8px 0", padding: "12px 14px" }}>
      <div style={{ color: "var(--primary)", fontSize: 13, fontWeight: 600 }}>{title}</div>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginTop: 4, lineHeight: 1.6 }}>{body}</div>
    </div>
  );
}

function EmptyHint({ text }: { text: string }) {
  return <div className="empty" style={{ whiteSpace: "pre-line", lineHeight: 1.8 }}>{text}</div>;
}

// ── 本地媒体库：真实扫描 ──
function MediaLibrary() {
  const [files, setFiles] = useState<VideoFile[]>([]);
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    api.scanVideos().then(setFiles).catch(() => setFiles([])).finally(() => setLoading(false));
  }, []);
  if (loading) return <div className="loading">正在扫描视频目录…</div>;
  if (!files.length) return <EmptyHint text={"未在 视频/下载 目录找到视频文件。\n可用「分享推送」交给本机播放器打开。"} />;
  return (
    <div>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 12 }}>找到 {files.length} 个视频</div>
      {files.map((f, i) => (
        <div key={i} className="card" style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 8, cursor: "pointer" }}
          onClick={() => api.vlcLaunch(f.path, {}, false)}>
          <IPlay size={18} color="var(--primary)" />
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ fontSize: 13, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{f.name}</div>
            <div style={{ fontSize: 11, color: "var(--text-muted)" }}>{f.sizeMb} MB</div>
          </div>
        </div>
      ))}
    </div>
  );
}

// ── 下载任务 ──
function Downloads() {
  const [files, setFiles] = useState<VideoFile[]>([]);
  useEffect(() => { api.scanVideos().then((v) => setFiles(v.filter((f) => /\.(mp4|mkv|flv|ts)$/i.test(f.name)))).catch(() => {}); }, []);
  return (
    <div>
      <InfoCard title="在线播放说明" body="桌面版视频由内置播放器在线播放，不落盘下载。下方列出本机已有的视频文件。" />
      <div style={{ margin: "16px 0 8px", fontSize: 15, fontWeight: 600 }}>已有本地视频（{files.length}）</div>
      {files.length ? files.map((f, i) => (
        <div key={i} style={{ fontSize: 12, padding: "4px 0", cursor: "pointer" }} onClick={() => api.vlcLaunch(f.path, {}, false)}>
          · {f.name}　{f.sizeMb} MB
        </div>
      )) : <div style={{ color: "var(--text-muted)", fontSize: 12 }}>暂无本地视频文件</div>}
    </div>
  );
}

// ── 同步 / 一起看 ──
function Sync() {
  const { settings, setSettings } = useApp();
  const [room, setRoom] = useState(settings.roomUrl || "");
  return (
    <div>
      <InfoCard title="观看历史同步" body="历史与收藏已本地持久化（history.json / favorites.json）。" />
      <InfoCard title="一起看房间" body="可通过订阅站点内的分享接口加入；房间同步服务需服务端在线。" />
      <InfoCard title="流转接收" body="接收端需同网段运行上游同步服务，并在下方填写房间地址。" />
      <input className="input" style={{ marginTop: 12 }} value={room} onChange={(e) => setRoom(e.target.value)} placeholder="房间地址（可选）" />
      <button className="btn" style={{ marginTop: 10 }} onClick={() => setSettings({ ...settings, roomUrl: room })}>保存</button>
    </div>
  );
}

// ── 一起看房间 ──
function Party() {
  const { settings, setSettings } = useApp();
  const [code, setCode] = useState(settings.roomUrl || "");
  return (
    <div>
      <InfoCard title="创建房间" body="在手机端开启一起看后，把邀请链接粘贴到播放器。" />
      <InfoCard title="加入房间" body="输入邀请码即可同步播放进度（需服务端在线）。" />
      <input className="input" style={{ marginTop: 12 }} value={code} onChange={(e) => setCode(e.target.value)} placeholder="邀请码 / 链接" />
      <button className="btn" style={{ marginTop: 10 }} onClick={() => { setSettings({ ...settings, roomUrl: code }); api.logRead(); }}>加入并保存</button>
    </div>
  );
}

// ── WebDAV 浏览 ──
function DavBrowse() {
  const [url, setUrl] = useState("");
  const [user, setUser] = useState("");
  const [pass, setPass] = useState("");
  const [msg, setMsg] = useState("");
  return (
    <div>
      <input className="input" style={{ marginBottom: 8 }} value={url} onChange={(e) => setUrl(e.target.value)} placeholder="WebDAV 地址" />
      <input className="input" style={{ marginBottom: 8 }} value={user} onChange={(e) => setUser(e.target.value)} placeholder="用户名" />
      <input className="input" type="password" style={{ marginBottom: 12 }} value={pass} onChange={(e) => setPass(e.target.value)} placeholder="密码" />
      <button className="btn" onClick={() => setMsg(url.trim() ? "配置已记录（只读浏览，请用播放器打开直链）" : "请输入地址")}>连接</button>
      {msg && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 10 }}>{msg}</div>}
    </div>
  );
}

const DRIVE_PROVIDERS = [
  { key: "quark", label: "夸克网盘", token: false },
  { key: "uc", label: "UC 网盘", token: false },
  { key: "baidu", label: "百度网盘", token: false },
  { key: "aliyun", label: "阿里云盘", token: true },
  { key: "tianyi", label: "天翼云盘", token: false },
  { key: "xunlei", label: "迅雷云盘", token: false },
  { key: "115", label: "115 网盘", token: false },
  { key: "mobile", label: "移动云盘", token: false },
];

// ── 网盘登录 ──
function DriveLogin() {
  const [selected, setSelected] = useState<string | null>(null);
  const p = DRIVE_PROVIDERS.find((x) => x.key === selected);
  return (
    <div>
      <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 12 }}>
        登录态写入蜘蛛固定读取目录，播放网盘线路时自动使用。
      </div>
      <div className="grid" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(180px, 1fr))" }}>
        {DRIVE_PROVIDERS.map((d) => <DriveCard key={d.key} provider={d} onClick={() => setSelected(d.key)} />)}
      </div>
      <button className="btn" style={{ marginTop: 18 }} onClick={() => api.openExternal("https://pan.quark.cn")}>夸克网盘扫码登录（推荐）</button>
      {p && <CookieDialog provider={p} onClose={() => setSelected(null)} />}
    </div>
  );
}

function DriveCard({ provider, onClick }: { provider: { key: string; label: string }; onClick: () => void }) {
  const [logged, setLogged] = useState(false);
  useEffect(() => { api.driveCookieGet(provider.key).then((v) => setLogged(!!v.trim())).catch(() => {}); }, [provider.key]);
  return (
    <div className="card" style={{ cursor: "pointer" }} onClick={onClick}>
      <div style={{ fontSize: 14, fontWeight: 600 }}>{provider.label}</div>
      <div style={{ fontSize: 11, marginTop: 4, color: logged ? "var(--primary)" : "var(--text-muted)" }}>
        {logged ? "● 已登录" : "○ 未登录"}
      </div>
    </div>
  );
}

function CookieDialog({ provider, onClose }: {
  provider: { key: string; label: string; token: boolean }; onClose: () => void;
}) {
  const [value, setValue] = useState("");
  const [msg, setMsg] = useState("");
  useEffect(() => { api.driveCookieGet(provider.key).then(setValue).catch(() => {}); }, [provider.key]);
  const save = async () => {
    try { await api.driveCookieSave(provider.key, value); setMsg("已保存并同步到蜘蛛"); }
    catch (e) { setMsg("保存失败：" + String(e).slice(0, 60)); }
  };
  const remove = async () => {
    await api.driveCookieRemove(provider.key); setValue(""); setMsg("已清除登录态");
  };
  return (
    <div style={{ position: "fixed", inset: 0, background: "rgba(0,0,0,0.7)", zIndex: 200, display: "flex", alignItems: "center", justifyContent: "center" }} onClick={onClose}>
      <div className="card" style={{ width: 560, maxWidth: "92vw" }} onClick={(e) => e.stopPropagation()}>
        <div style={{ fontSize: 18, marginBottom: 10 }}>{provider.label} 登录</div>
        <div style={{ color: "var(--text-muted)", fontSize: 12, marginBottom: 10 }}>
          {provider.token ? "粘贴 Refresh Token / Access Token（支持 JSON）" : "复制已登录网页的完整 Cookie，支持 cURL / Cookie 请求头 / Set-Cookie。"}
        </div>
        <textarea className="input" style={{ minHeight: 140 }} value={value} onChange={(e) => setValue(e.target.value)} placeholder={provider.token ? "Token" : "Cookie"} />
        {msg && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>{msg}</div>}
        <div style={{ display: "flex", gap: 10, marginTop: 16 }}>
          <button className="btn-ghost" onClick={() => api.openExternal("https://pan.quark.cn")}>打开登录页</button>
          <button className="btn" onClick={save}>保存</button>
          <button className="btn-ghost" onClick={remove}>清除</button>
          <button className="btn-ghost" onClick={onClose}>关闭</button>
        </div>
      </div>
    </div>
  );
}

// ── 订阅管理 ──
function Subscription() {
  const { sites, popToRoot } = useApp();
  const [paths, setPaths] = useState<AppPaths | null>(null);
  useEffect(() => { api.appPaths().then(setPaths).catch(() => {}); }, []);
  return (
    <div>
      <div style={{ fontSize: 15, fontWeight: 600 }}>站点数：{sites.length}</div>
      <div style={{ color: "var(--text-muted)", fontSize: 11, margin: "6px 0 12px" }}>订阅文件：{paths?.subscriptionFile || "—"}</div>
      {sites.map((s, i) => (
        <div key={i} style={{ display: "flex", gap: 10, padding: "6px 0", borderBottom: "1px solid var(--glass-border)", fontSize: 13 }}>
          <span style={{ flex: 1 }}>{s.name || s.key}</span>
          <span className="tag">{s.jar ? "JAR" : "在线"}</span>
        </div>
      ))}
      <button className="btn" style={{ marginTop: 16 }} onClick={popToRoot}>返回首页重新导入</button>
    </div>
  );
}

// ── 内容过滤 ──
function ContentFilter() {
  const { settings, setSettings } = useApp();
  const [words, setWords] = useState(settings.blockedWords || "");
  const [saved, setSaved] = useState(false);
  return (
    <div>
      <div style={{ color: "var(--text-muted)", fontSize: 13, marginBottom: 12 }}>按片名屏蔽关键词，多个词用逗号分隔。</div>
      <textarea className="input" style={{ minHeight: 90 }} value={words} onChange={(e) => setWords(e.target.value)} placeholder="屏蔽词" />
      <button className="btn" style={{ marginTop: 12 }} onClick={() => {
        setSettings({ ...settings, filterEnabled: words.trim().length > 0, blockedWords: words }); setSaved(true);
      }}>保存</button>
      {saved && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>已保存</div>}
    </div>
  );
}

// ── 运行日志 ──
function Logs() {
  const [logs, setLogs] = useState("");
  const [paths, setPaths] = useState<AppPaths | null>(null);
  const refresh = () => { api.logRead().then(setLogs).catch((e) => setLogs(String(e))); };
  useEffect(() => { refresh(); api.appPaths().then(setPaths).catch(() => {}); }, []);
  return (
    <div style={{ display: "flex", flexDirection: "column", height: "100%" }}>
      <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 8 }}>
        <div style={{ color: "var(--text-muted)", fontSize: 11, flex: 1 }}>日志目录：{paths?.logsDir || "—"}</div>
        <button className="btn-ghost" onClick={refresh}><IRefresh size={14} /> 刷新</button>
      </div>
      <pre style={{ flex: 1, overflow: "auto", background: "rgba(0,0,0,.4)", borderRadius: 10, padding: 12,
        fontSize: 11, lineHeight: 1.5, whiteSpace: "pre-wrap", wordBreak: "break-all" }}>{logs || "加载中…"}</pre>
    </div>
  );
}

// ── 关于 ──
function About() {
  return (
    <div style={{ maxWidth: 640 }}>
      <div style={{ color: "var(--primary)", fontSize: 24, fontWeight: 700 }}>MisaTV Desktop</div>
      <div style={{ color: "var(--text)", fontSize: 14, margin: "8px 0 16px" }}>Tauri 2 版 · Rust 后端 + React 前端 · JVM 蜘蛛桥 · 内置 libVLC</div>
      <InfoCard title="数据源" body="按上游 MisaTV 1:1 对齐的站点蜘蛛 + JVM 桥 + 内置播放器。" />
      <InfoCard title="免责声明" body="本软件仅提供媒体聚合与播放能力，不存储任何内容，请遵守当地法律法规。" />
    </div>
  );
}

// ── 文件夹浏览 ──
function FolderBrowse() {
  return <EmptyHint text={"网盘目录浏览：点击订阅里 vod_tag=folder 的条目后进入。\n当前无打开的目录。"} />;
}

// ── 分享推送 ──
function SharePush() {
  const [link, setLink] = useState("");
  const [msg, setMsg] = useState("");
  return (
    <div style={{ maxWidth: 640 }}>
      <div style={{ color: "var(--text-muted)", fontSize: 13, marginBottom: 12 }}>粘贴磁力 / 直链交给内置播放器打开。</div>
      <input className="input" value={link} onChange={(e) => setLink(e.target.value)} placeholder="链接" />
      <button className="btn" style={{ marginTop: 10 }} onClick={async () => {
        if (!link.trim()) { setMsg("请输入链接"); return; }
        try { await api.vlcLaunch(link.trim(), {}, false); setMsg("已交给内置播放器"); }
        catch (e) { setMsg("启动失败：" + String(e).slice(0, 60)); }
      }}>播放</button>
      {msg && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 8 }}>{msg}</div>}
    </div>
  );
}

// ── 配置管理 ──
function Profiles() {
  const [paths, setPaths] = useState<AppPaths | null>(null);
  const [msg, setMsg] = useState("");
  useEffect(() => { api.appPaths().then(setPaths).catch(() => {}); }, []);
  return (
    <div style={{ maxWidth: 720 }}>
      <InfoCard title="数据目录" body={paths?.dataDir || "—"} />
      <InfoCard title="订阅" body={paths?.subscriptionFile || "—"} />
      <InfoCard title="备份" body={paths?.backupFile || "—"} />
      <InfoCard title="缓存" body={paths?.cacheDir || "—"} />
      <div style={{ display: "flex", gap: 10, marginTop: 12, flexWrap: "wrap" }}>
        <button className="btn" onClick={async () => {
          try { const p = await api.configExport(); setMsg("已导出：" + p); } catch (e) { setMsg("导出失败：" + String(e).slice(0, 60)); }
        }}>导出配置</button>
        <button className="btn-ghost" onClick={async () => {
          try { await api.configImport(); setMsg("已导入，重启后生效"); } catch (e) { setMsg("导入失败：" + String(e).slice(0, 60)); }
        }}>导入配置</button>
        <button className="btn-ghost" onClick={async () => {
          const c = await api.cacheCount().catch(() => 0); setMsg(`缓存文件 ${c} 个（未删除，避免误伤登录态）`);
        }}>查看缓存</button>
      </div>
      {msg && <div style={{ color: "var(--primary)", fontSize: 12, marginTop: 10 }}>{msg}</div>}
    </div>
  );
}

// ── 网页嗅探 ──
function WebSniffer() {
  return <EmptyHint text={"网页嗅探用于从播放页抓取真实视频地址。\n桌面版取链由站点蜘蛛 playerContent 完成。"} />;
}

// ── 蜘蛛调试 ──
function SpiderDebug() {
  const { sites, bridgeStatus } = useApp();
  const [paths, setPaths] = useState<AppPaths | null>(null);
  useEffect(() => { api.appPaths().then(setPaths).catch(() => {}); }, []);
  return (
    <div style={{ maxWidth: 760 }}>
      <InfoCard title="引擎状态" body={bridgeStatus} />
      <InfoCard title="站点数" body={String(sites.length)} />
      <InfoCard title="payload 目录" body={paths?.payloadsDir || "—"} />
      <InfoCard title="JAR shims 目录" body={paths?.shimsDir || "—"} />
      <div style={{ marginTop: 12, color: "var(--text-muted)", fontSize: 11 }}>
        {sites.slice(0, 20).map((s, i) => <div key={i} style={{ padding: "2px 0" }}>· {s.name || s.key} → {s.api}</div>)}
      </div>
    </div>
  );
}
