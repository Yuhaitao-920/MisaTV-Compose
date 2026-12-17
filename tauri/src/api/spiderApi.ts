// 蜘蛛高层 API：对齐 Kotlin AppState 的 home/category/detail/search/play 调用。
import { spiderJson } from "./bridge";
import { siteClassName } from "./types";
import type { Site, Vod, CategoryResult } from "./types";

function extOf(site: Site): string {
  const e = site.ext;
  if (typeof e === "string") return e;
  if (e == null) return "";
  return JSON.stringify(e);
}

/** 站点首页：分类 + 视频列表。 */
export async function loadHome(site: Site): Promise<CategoryResult> {
  const raw = await spiderJson<unknown>(siteClassName(site), "homeContent", [extOf(site)], 60_000);
  return normalizeHome(raw);
}

/** 分类内容。 */
export async function loadCategory(site: Site, typeId: string, page = "1", filters = ""): Promise<CategoryResult> {
  const raw = await spiderJson<unknown>(siteClassName(site), "categoryContent",
    [extOf(site), typeId, page, filters], 60_000);
  return normalizeHome(raw);
}

/** 影片详情（返回第一条 vod）。 */
export async function loadDetail(site: Site, id: string): Promise<Vod | null> {
  const raw = await spiderJson<unknown>(siteClassName(site), "detailContent", [extOf(site), id], 60_000);
  const list = extractList(raw);
  return list[0] ?? null;
}

/** 搜索。 */
export async function search(site: Site, keyword: string, quick = false): Promise<Vod[]> {
  const raw = await spiderJson<unknown>(siteClassName(site), "searchContent",
    [extOf(site), keyword, quick ? "1" : "0"], 60_000);
  return extractList(raw);
}

/** 取播放地址。 */
export interface PlayResult { url: string; parse: number; header?: Record<string, string>; ua?: string; }
export async function loadPlay(site: Site, flag: string, playId: string): Promise<PlayResult> {
  const raw = await spiderJson<unknown>(siteClassName(site), "playerContent",
    [extOf(site), flag, playId, ""], 60_000);
  if (typeof raw === "string") return { url: raw, parse: 0 };
  const o = (raw ?? {}) as Record<string, unknown>;
  return {
    url: String(o.url ?? ""),
    parse: Number(o.parse ?? 0),
    header: (o.header ?? {}) as Record<string, string>,
    ua: String(o.ua ?? ""),
  };
}

function extractList(raw: unknown): Vod[] {
  if (Array.isArray(raw)) return raw as Vod[];
  if (raw && typeof raw === "object") {
    const o = raw as Record<string, unknown>;
    if (Array.isArray(o.list)) return o.list as Vod[];
  }
  return [];
}

/** 归一化 homeContent / categoryContent 结果（对齐 Kotlin parseDesktopHome）。 */
function normalizeHome(raw: unknown): CategoryResult {
  const empty: CategoryResult = { categories: [], list: [], page: 1, pagecount: 1 };
  if (!raw || typeof raw !== "object") return empty;
  const o = raw as Record<string, unknown>;
  const cats = (Array.isArray(o.class) ? o.class : []) as Array<Record<string, unknown>>;
  return {
    categories: cats.map((c) => ({
      typeId: String(c.type_id ?? c.typeId ?? ""),
      typeName: String(c.type_name ?? c.typeName ?? ""),
    })),
    list: extractList(raw),
    page: Number(o.page ?? 1),
    pagecount: Number(o.pagecount ?? 1),
  };
}

/** 解析 vod_play_from / vod_play_url 为分线路剧集。 */
export function parseEpisodes(vod: Vod): Array<{ flag: string; episodes: Array<{ name: string; url: string }> }> {
  const flags = (vod.playFrom || "").split("$$$").filter(Boolean);
  const groups = (vod.playUrl || "").split("$$$");
  return flags.map((flag, i) => {
    const block = groups[i] ?? "";
    const eps = block.split("#").map((seg) => {
      const idx = seg.lastIndexOf("$");
      if (idx < 0) return { name: seg.trim(), url: seg.trim() };
      return { name: seg.slice(0, idx).trim(), url: seg.slice(idx + 1).trim() };
    }).filter((e) => e.url);
    return { flag, episodes: eps };
  });
}
