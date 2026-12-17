import { useMemo, useRef, useState } from "react";
import { useApp } from "../state";
import { IBack, IPlay, IPause, IRefresh } from "../components/Icon";
import { VideoPlayer, isHlsSource } from "../components/VideoPlayer";
import { api } from "../api/bridge";

interface Props {
  name: string; url: string; ua?: string; referer?: string;
  headers?: Record<string, string>;
  source: { name: string; url: string; api: string; ua: string; epg: string; logo: string };
}

export function LivePlayerPage({ name, url, ua, referer, headers }: Props) {
  const { pop } = useApp();
  const [paused, setPaused] = useState(false);
  const [showControls, setShowControls] = useState(true);
  const [reloadKey, setReloadKey] = useState(0);
  const [error, setError] = useState("");
  const videoRef = useRef<HTMLVideoElement>(null);

  // 直播源常需 Referer/UA，合并进 hls.js 的 httpHeaders。
  const mergedHeaders = useMemo(() => {
    const h: Record<string, string> = { ...(headers || {}) };
    if (ua && !h["User-Agent"]) h["User-Agent"] = ua;
    if (referer && !h["Referer"]) h["Referer"] = referer;
    return h;
  }, [headers, ua, referer]);

  const togglePlay = () => {
    const v = videoRef.current;
    if (!v) return;
    if (v.paused) { v.play(); setPaused(false); } else { v.pause(); setPaused(true); }
  };

  return (
    <div className="player-root" onMouseMove={() => setShowControls(true)}>
      <VideoPlayer key={reloadKey} src={url} headers={mergedHeaders} playerRef={videoRef} muted
        className="player-video"
        style={{ width: "100%", height: "100%", objectFit: "contain", background: "#000" }}
        onClick={togglePlay}
        onError={(msg) => setError(msg)} />
      {error && (
        <div className="toast" style={{ color: "var(--live)", top: 80, display: "flex", alignItems: "center", gap: 12 }}>
          <span>{error}</span>
          {url && <button className="btn" style={{ padding: "4px 10px", fontSize: 11 }}
            onClick={() => api.vlcLaunch(url, mergedHeaders, true).catch((e) => setError(`内置播放器启动失败: ${e}`))}>
            用内置播放器打开
          </button>}
        </div>
      )}
      {isHlsSource(url) && !error && (
        <div style={{ position: "absolute", top: 66, left: 20, zIndex: 2, opacity: 0.7 }} className="tag">HLS</div>
      )}
      {showControls && (
        <>
          <div className="player-top">
            <button className="icon-btn" onClick={pop}><IBack size={26} /></button>
            <div style={{ flex: 1, fontSize: 16, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{name} · 直播</div>
            <button className="icon-btn" onClick={() => { setReloadKey((k) => k + 1); setError(""); }} title="重新加载"><IRefresh size={22} /></button>
          </div>
          <div className="player-center">
            <button className="round-btn main" onClick={togglePlay}>{paused ? <IPlay size={30} /> : <IPause size={30} />}</button>
          </div>
        </>
      )}
    </div>
  );
}
