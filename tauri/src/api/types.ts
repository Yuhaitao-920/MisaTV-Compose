// 与 Rust 后端 models.rs 对齐的类型定义。

export interface Site {
  key: string;
  name: string;
  api: string;
  ext: unknown;
  searchable: number;
  jar: string;
  spider: string;
}

export interface Episode {
  name: string;
  url: string;
  flag: string;
  headers: Record<string, string>;
}

export interface Vod {
  id: string;
  name: string;
  pic: string;
  remarks: string;
  playFrom: string;
  playUrl: string;
  vodType: string;
  year: string;
  area: string;
  actor: string;
  director: string;
  description: string;
  categoryId: string;
  vodTag: string;
  episodes: Episode[];
  isFolder: boolean;
  action: string;
}

export interface Category {
  typeId: string;
  typeName: string;
}

export interface CategoryResult {
  categories: Category[];
  list: Vod[];
  page: number;
  pagecount: number;
}

export interface LiveChannel {
  name: string;
  url: string;
  group: string;
  logo: string;
  epg: string;
  ua: string;
  referer: string;
  header: Record<string, string>;
}

export interface LiveSource {
  name: string;
  url: string;
  api: string;
  ua: string;
  epg: string;
  logo: string;
}

export interface BridgeReply {
  ok: boolean;
  data: string;
  pp: number;
}

export interface HistoryItem {
  key: string;
  site: string;
  title: string;
  pic: string;
  playId: string;
  flag: string;
  ts: number;
}

export interface Settings {
  danmaku: boolean;
  autoplay: boolean;
  speed: number;
  playerPath: string;
  liveUa: string;
  filterEnabled?: boolean;
  blockedWords?: string;
  liveUaGlobal?: string;
  assrtToken?: string;
  skipIntro?: number;
  skipOutro?: number;
  epgUrl?: string;
  roomUrl?: string;
  theme?: string;
}

export interface AppPaths {
  dataDir: string;
  logsDir: string;
  cacheDir: string;
  payloadsDir: string;
  shimsDir: string;
  subscriptionFile: string;
  backupFile: string;
}

export interface VideoFile {
  name: string;
  path: string;
  sizeMb: number;
}

export function siteClassName(site: Site): string {
  let a = (site.api || "").split("?")[0].trim();
  if (a.startsWith("csp_")) return "com.github.catvod.spider." + a.slice(4);
  if (a.includes(".")) return a;
  return "com.github.catvod.spider." + a;
}

export function siteDisplayName(site: Site): string {
  return site.name || site.key;
}
