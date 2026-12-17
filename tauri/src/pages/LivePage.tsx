import { useEffect, useState } from "react";
import { useApp } from "../state";
import { api } from "../api/bridge";
import type { LiveChannel } from "../api/types";
import { IPlay, IRefresh } from "../components/Icon";

export default function LivePage() {
  const { liveSources, push, settings } = useApp();
  const [channels, setChannels] = useState<LiveChannel[]>([]);
  const [group, setGroup] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  const load = async () => {
    setLoading(true); setError(""); setChannels([]);
    const all: LiveChannel[] = [];
    for (const src of liveSources) {
      try {
        let raw = "";
        if (src.url.toUpperCase().startsWith("HTTP")) {
          raw = await api.contentFetch(src.url, src.ua || settings.liveUa || undefined);
        } else {
          raw = src.url; // 直接是 M3U/JSON 文本
        }
        const chs = src.api
          ? await api.liveParse(raw, src.name, src.ua || settings.liveUa || "", "")
          : await api.liveParse(raw, src.name, src.ua || settings.liveUa || "", "");
        all.push(...chs);
        setChannels([...all]);
      } catch (e) {
        setError(`源「${src.name}」加载失败：${String(e).slice(0, 60)}`);
      }
    }
    setLoading(false);
  };

  useEffect(() => { if (liveSources.length) load(); }, [liveSources.length]);

  const groups = Array.from(new Set(channels.map((c) => c.group || "默认")));
  const shown = group ? channels.filter((c) => c.group === group) : channels;

  if (liveSources.length === 0) {
    return <div className="page"><div className="page-title">直播</div>
      <div className="empty">还没有直播源<br /><span style={{ color: "var(--primary)" }}>去「功能 → 导入源」添加直播订阅</span></div></div>;
  }

  return (
    <div className="page">
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 16 }}>
        <div className="page-title" style={{ margin: 0, flex: 1 }}>直播（{channels.length} 频道）</div>
        <button className="btn-ghost" onClick={load}><IRefresh size={16} /> 刷新</button>
      </div>
      {loading && <div className="loading"><div className="spinner" />加载频道…</div>}
      {error && <div className="empty" style={{ color: "var(--live)" }}>{error}</div>}
      {groups.length > 1 && (
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 16 }}>
          <button className={!group ? "tag tag-primary" : "tag"} onClick={() => setGroup("")}>全部</button>
          {groups.map((g) => <button key={g} className={group === g ? "tag tag-primary" : "tag"}
            onClick={() => setGroup(g)}>{g}</button>)}
        </div>
      )}
      <div className="grid" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(160px, 1fr))" }}>
        {shown.map((c, i) => (
          <div key={c.url + i} className="card vod-card" style={{ padding: 12 }}
            onClick={() => push({ kind: "livePlayer", source: { name: "", url: c.url, api: "", ua: c.ua, epg: c.epg, logo: c.logo }, name: c.name, url: c.url, ua: c.ua, referer: c.referer, headers: c.header })}>
            <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
              {c.logo && <img src={c.logo} style={{ width: 32, height: 32, objectFit: "contain" }} alt="" />}
              <div style={{ flex: 1, overflow: "hidden" }}>
                <div style={{ fontSize: 13, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{c.name}</div>
                <div style={{ fontSize: 11, color: "var(--text-muted)" }}>{c.group}</div>
              </div>
              <IPlay size={16} color="var(--primary)" />
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
