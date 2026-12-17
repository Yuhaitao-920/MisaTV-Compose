// Tauri invoke 封装：所有 Rust command 的统一入口。
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import type { Site, LiveSource, LiveChannel, BridgeReply, HistoryItem, Settings, Vod, CategoryResult, AppPaths, VideoFile } from "./types";

export const api = {
  greeting: () => invoke<string>("app_greeting"),

  // 蜘蛛桥
  spiderInit: (sites: Site[]) => invoke<boolean>("spider_init", { sites }),
  spiderCall: (className: string, method: string, args: string[], timeoutMs?: number) =>
    invoke<BridgeReply>("spider_call", { className, method, args, timeoutMs }),
  spiderUiCommand: (cmd: string, opts?: { node?: string; text?: string; checked?: boolean; which?: number; dlg?: string }) =>
    invoke<void>("spider_ui_command", {
      cmd, node: opts?.node ?? "", text: opts?.text ?? "",
      checked: opts?.checked ?? null, which: opts?.which ?? null, dlg: opts?.dlg ?? "",
    }),
  spiderStatus: () => invoke<boolean>("spider_status"),
  spiderShutdown: () => invoke<void>("spider_shutdown"),

  // 存储
  sitesLoad: () => invoke<Site[]>("sites_load"),
  sitesSave: (sites: Site[]) => invoke<void>("sites_save", { sites }),
  liveSourcesLoad: () => invoke<LiveSource[]>("live_sources_load"),
  liveSourcesSave: (v: LiveSource[]) => invoke<void>("live_sources_save", { v }),
  historyLoad: () => invoke<HistoryItem[]>("history_load"),
  historyAdd: (item: HistoryItem) => invoke<HistoryItem[]>("history_add", { item }),
  historySave: (v: HistoryItem[]) => invoke<void>("history_save", { v }),
  historyClear: () => invoke<void>("history_clear"),
  favoritesLoad: () => invoke<HistoryItem[]>("favorites_load"),
  favoritesSave: (v: HistoryItem[]) => invoke<void>("favorites_save", { v }),
  settingsLoad: () => invoke<Settings>("settings_load"),
  settingsSave: (s: Settings) => invoke<void>("settings_save", { s }),

  // 解析 / 抓取
  liveParse: (raw: string, sourceLabel?: string, ua?: string, referer?: string) =>
    invoke<LiveChannel[]>("live_parse", { raw, sourceLabel, defaultUa: ua, defaultReferer: referer }),
  contentFetch: (url: string, ua?: string, referer?: string, timeoutMs?: number) =>
    invoke<string>("content_fetch", { url, ua, referer, timeoutMs }),

  // 内置 libVLC 兜底（特殊格式）
  vlcAvailable: () => invoke<boolean>("vlc_available"),
  vlcLaunch: (url: string, headers?: Record<string, string>, fullscreen?: boolean) =>
    invoke<void>("vlc_launch", { url, headers: headers ?? {}, fullscreen: fullscreen ?? true }),
  vlcStop: () => invoke<void>("vlc_stop"),

  // 系统能力（工具页 / 设置子页）
  appPaths: () => invoke<AppPaths>("app_paths"),
  logRead: () => invoke<string>("log_read"),
  scanVideos: () => invoke<VideoFile[]>("scan_videos"),
  configExport: () => invoke<string>("config_export"),
  configImport: () => invoke<void>("config_import"),
  cacheCount: () => invoke<number>("cache_count"),
  driveCookieGet: (provider: string) => invoke<string>("drive_cookie_get", { provider }),
  driveCookieSave: (provider: string, value: string) => invoke<void>("drive_cookie_save", { provider, value }),
  driveCookieRemove: (provider: string) => invoke<void>("drive_cookie_remove", { provider }),
  openExternal: (target: string) => invoke<void>("open_external", { target }),
};

/** 调用蜘蛛方法并解析 JSON 结果（多数方法返回 JSON 字符串）。 */
export async function spiderJson<T>(className: string, method: string, args: string[], timeoutMs?: number): Promise<T> {
  const reply = await api.spiderCall(className, method, args, timeoutMs);
  if (!reply.ok) throw new Error(reply.data || "蜘蛛调用失败");
  try {
    return JSON.parse(reply.data) as T;
  } catch {
    return reply.data as unknown as T;
  }
}

/** 订阅对话框事件（二维码/配置框）。 */
export function onSpiderDialog(cb: (payload: unknown) => void) {
  return listen("spider-dialog", (e) => cb(e.payload));
}

export type { Site, Vod, CategoryResult, LiveChannel, LiveSource, HistoryItem, Settings, BridgeReply, AppPaths, VideoFile };
