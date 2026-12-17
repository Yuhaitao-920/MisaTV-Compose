import { useEffect, useRef, useState } from "react";
import { useApp } from "../state";
import { loadPlay, parseEpisodes } from "../api/spiderApi";
import type { Site, Vod } from "../api/types";
import { IBack, IPlay, IPause, IRefresh } from "../components/Icon";
import { VideoPlayer, isHlsSource } from "../components/VideoPlayer";
import { api } from "../api/bridge";

interface Props {
  site: Site; vod: Vod; flag: string; playId: string; epIndex: number; title: string;
}

export function PlayerPage({ site, vod, flag, playId, title }: Props) {
  const { pop, push } = useApp();
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [url, setUrl] = useState("");
  const [headers, setHeaders] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [paused, setPaused] = useState(false);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [showControls, setShowControls] = useState(true);
  const [speed, setSpeed] = useState(1);
  const groups = parseEpisodes(vod);
  const group = groups.find((g) => g.flag === flag) || groups[0];

  const loadUrl = async () => {
    setLoading(true); setError("");
    try {
      const r = await loadPlay(site, flag, playId);
      if (!r.url) throw new Error("未取得播放地址");
      setUrl(r.url);
      setHeaders(r.header || {});
    } catch (e) { setError(String(e).slice(0, 120)); }
    finally { setLoading(false); }
  };

  useEffect(() => { loadUrl(); }, [site.key, flag, playId]);

  const togglePlay = () => {
    const v = videoRef.current;
    if (!v) return;
    if (v.paused) { v.play(); setPaused(false); } else { v.pause(); setPaused(true); }
  };

  const seek = (delta: number) => {
    const v = videoRef.current;
    if (v) v.currentTime = Math.max(0, Math.min(v.duration || 0, v.currentTime + delta));
  };

  const fmt = (s: number) => {
    if (!isFinite(s)) return "00:00";
    const m = Math.floor(s / 60), sec = Math.floor(s % 60);
    return `${String(m).padStart(2, "0")}:${String(sec).padStart(2, "0")}`;
  };

  return (
    <div className="player-root" onMouseMove={() => setShowControls(true)}>
      {url ? (
        <VideoPlayer src={url} headers={headers} playerRef={videoRef}
          className="player-video"
          style={{ width: "100%", height: "100%", objectFit: "contain", background: "#000" }}
          onClick={togglePlay}
          onReady={() => { setDuration(videoRef.current?.duration || 0); }}
          onTimeUpdate={(t, d) => { setTime(t); if (isFinite(d)) setDuration(d); }}
          onError={(msg) => setError(msg)} />
      ) : (
        <div className="player-video" />
      )}

      {loading && <div className="loading" style={{ position: "absolute", inset: 0 }}><div className="spinner" />正在解析播放地址…</div>}
      {error && (
        <div className="toast" style={{ color: "var(--live)", top: 80, display: "flex", alignItems: "center", gap: 12 }}>
          <span>{error}</span>
          {url && <button className="btn" style={{ padding: "4px 10px", fontSize: 11 }}
            onClick={() => api.vlcLaunch(url, headers, true).catch((e) => setError(`内置播放器启动失败: ${e}`))}>
            用内置播放器打开
          </button>}
        </div>
      )}
      {url && isHlsSource(url) && !error && (
        <div style={{ position: "absolute", top: 66, left: 20, zIndex: 2, opacity: 0.7 }} className="tag">HLS</div>
      )}

      {showControls && (
        <>
          <div className="player-top">
            <button className="icon-btn" onClick={pop}><IBack size={26} /></button>
            <div style={{ flex: 1, fontSize: 16, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{title}</div>
            <button className="icon-btn" onClick={loadUrl} title="刷新取流"><IRefresh size={22} /></button>
          </div>

          <div className="player-center" onClick={(e) => e.stopPropagation()}>
            <button className="round-btn" onClick={() => seek(-10)}>«</button>
            <button className="round-btn main" onClick={togglePlay}>{paused ? <IPlay size={30} /> : <IPause size={30} />}</button>
            <button className="round-btn" onClick={() => seek(10)}>»</button>
          </div>

          <div className="player-bottom">
            <input type="range" min={0} max={duration || 0} step={0.1} value={time}
              onChange={(e) => { const v = videoRef.current; if (v) v.currentTime = Number(e.target.value); }}
              style={{ width: "100%" }} />
            <div style={{ display: "flex", alignItems: "center", gap: 14, marginTop: 8, color: "#fff", fontSize: 12 }}>
              <span>{fmt(time)} / {fmt(duration)}</span>
              <span style={{ flex: 1 }} />
              <select value={speed} onChange={(e) => {
                const s = Number(e.target.value); setSpeed(s);
                if (videoRef.current) videoRef.current.playbackRate = s;
              }} style={{ background: "transparent", color: "#fff", border: "1px solid rgba(255,255,255,.3)", borderRadius: 6, padding: "3px 6px" }}>
                {[0.5, 0.75, 1, 1.25, 1.5, 2].map((s) => <option key={s} value={s} style={{ color: "#000" }}>{s}x</option>)}
              </select>
            </div>
            {group && group.episodes.length > 1 && (
              <div style={{ display: "flex", gap: 8, marginTop: 10, overflowX: "auto" }}>
                {group.episodes.slice(0, 60).map((ep, i) => (
                  <button key={i} className={i === group.episodes.findIndex(e => e.url === playId) ? "btn" : "btn-ghost"}
                    style={{ flexShrink: 0, padding: "5px 10px", fontSize: 11 }}
                    onClick={() => push({ kind: "player", site, vod, flag, playId: ep.url, epIndex: i, title: `${vod.name} · ${ep.name}` })}>
                    {ep.name || i + 1}
                  </button>
                ))}
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
}
