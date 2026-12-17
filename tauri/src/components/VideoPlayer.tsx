// 视频播放组件：m3u8 用 hls.js（WebView2 原生不支持 HLS），其它格式用原生 <video>。
// 阶段4：特殊格式（mkv/ts/非常见编码）由 Rust 内置 libVLC 转本地流兜底。
import { useEffect, useRef, useState } from "react";
import Hls from "hls.js";

interface Props {
  src: string;
  headers?: Record<string, string>;
  autoPlay?: boolean;
  muted?: boolean;
  onError?: (msg: string) => void;
  onReady?: () => void;
  onTimeUpdate?: (time: number, duration: number) => void;
  style?: React.CSSProperties;
  className?: string;
  onClick?: () => void;
  playerRef?: React.MutableRefObject<HTMLVideoElement | null>;
}

export function VideoPlayer({
  src, headers, autoPlay = true, muted = false,
  onError, onReady, onTimeUpdate, style, className, onClick, playerRef,
}: Props) {
  const innerRef = useRef<HTMLVideoElement | null>(null);
  const hlsRef = useRef<Hls | null>(null);
  const [failed, setFailed] = useState(false);

  const isHls = isHlsSource(src);

  useEffect(() => {
    const video = innerRef.current;
    if (playerRef) playerRef.current = video;
    if (!video || !src) return;
    setFailed(false);
    hlsRef.current?.destroy();
    hlsRef.current = null;

    const cleanup = () => { hlsRef.current?.destroy(); hlsRef.current = null; };

    if (isHls && Hls.isSupported()) {
      const hls = new Hls({
        enableWorker: true,
        lowLatencyMode: false,
        backBufferLength: 90,
        // hls.js 1.x 用 xhrSetup 注入请求头；浏览器可能拒绝覆盖 User-Agent/Referer，忽略即可。
        xhrSetup: (xhr) => {
          for (const [k, v] of Object.entries(headers || {})) {
            try { xhr.setRequestHeader(k, v); } catch { /* unsafe header，忽略 */ }
          }
        },
      });
      hlsRef.current = hls;
      hls.loadSource(src);
      hls.attachMedia(video);
      hls.on(Hls.Events.MANIFEST_PARSED, () => {
        onReady?.();
        if (autoPlay) video.play().catch(() => {});
      });
      hls.on(Hls.Events.ERROR, (_e, data) => {
        if (data.fatal) {
          setFailed(true);
          onError?.(`HLS 播放失败: ${data.type}/${data.details}（将尝试内置 libVLC 兜底）`);
        }
      });
      return cleanup;
    }

    // 原生可播（mp4/webm）或 Safari 原生 HLS。
    // 注意：原生 <video> 无法附加自定义 Referer/UA，需鉴权的非 HLS 流留给 libVLC 兜底。
    video.src = src;
    video.load();
    if (autoPlay) video.play().catch(() => {});
    return cleanup;
  }, [src]);

  return (
    <video ref={(el) => { innerRef.current = el; if (playerRef) playerRef.current = el; }}
      className={className} style={style} playsInline autoPlay={autoPlay} muted={muted}
      onClick={onClick}
      onLoadedMetadata={() => onReady?.()}
      onTimeUpdate={(e) => onTimeUpdate?.(e.currentTarget.currentTime, e.currentTarget.duration)}
      onError={() => { setFailed(true); onError?.("视频格式无法播放（将尝试内置 libVLC 兜底）"); }}
      data-failed={failed ? "1" : "0"} />
  );
}

export function isHlsSource(url: string): boolean {
  return /\.m3u8($|\?)/i.test(url) || /m3u8/i.test(url);
}
