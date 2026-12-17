// 全局应用状态（对齐 Kotlin AppState）：站点、路由栈、历史、收藏、设置。
import React, { createContext, useContext, useEffect, useState, useCallback } from "react";
import { api } from "./api/bridge";
import type { Site, Vod, HistoryItem, Settings, LiveSource } from "./api/types";

export type Tab = "home" | "search" | "live" | "library" | "features" | "settings";

export type Route =
  | { kind: "detail"; site: Site; vod: Vod }
  | { kind: "category"; site: Site; name: string; typeId: string }
  | { kind: "player"; site: Site; vod: Vod; flag: string; playId: string; epIndex: number; title: string }
  | { kind: "livePlayer"; source: LiveSource; name: string; url: string; ua?: string; referer?: string; headers?: Record<string, string> }
  | { kind: "tool"; tool: string }
  | { kind: "settingsSub"; sub: string };

interface AppCtx {
  tab: Tab;
  setTab: (t: Tab) => void;
  stack: Route[];
  push: (r: Route) => void;
  pop: () => void;
  popToRoot: () => void;
  sites: Site[];
  setSites: (s: Site[]) => void;
  liveSources: LiveSource[];
  setLiveSources: (s: LiveSource[]) => void;
  history: HistoryItem[];
  addHistory: (item: HistoryItem) => Promise<void>;
  setHistory: (v: HistoryItem[]) => void;
  clearHistory: () => Promise<void>;
  favorites: HistoryItem[];
  setFavorites: (v: HistoryItem[]) => void;
  toggleFavorite: (item: HistoryItem) => Promise<void>;
  settings: Settings;
  setSettings: (s: Settings) => void;
  searchKeyword: string;
  requestSearch: (kw: string) => void;
  bridgeReady: boolean;
  bridgeStatus: string;
}

const Ctx = createContext<AppCtx | null>(null);

const DEFAULT_SETTINGS: Settings = {
  danmaku: true, autoplay: true, speed: 1, playerPath: "", liveUa: "",
  filterEnabled: false, blockedWords: "", liveUaGlobal: "", assrtToken: "",
  skipIntro: 0, skipOutro: 0, epgUrl: "", roomUrl: "", theme: "dark",
};

export function AppProvider({ children }: { children: React.ReactNode }) {
  const [tab, setTab] = useState<Tab>("home");
  const [stack, setStack] = useState<Route[]>([]);
  const [sites, setSitesState] = useState<Site[]>([]);
  const [liveSources, setLiveSourcesState] = useState<LiveSource[]>([]);
  const [history, setHistoryState] = useState<HistoryItem[]>([]);
  const [favorites, setFavoritesState] = useState<HistoryItem[]>([]);
  const [settings, setSettingsState] = useState<Settings>(DEFAULT_SETTINGS);
  const [searchKeyword, setSearchKeyword] = useState("");
  const [bridgeReady, setBridgeReady] = useState(false);
  const [bridgeStatus, setBridgeStatus] = useState("未启动");

  // 首次加载存储。
  useEffect(() => {
    (async () => {
      try {
        const [s, ls, h, fav, cfg] = await Promise.all([
          api.sitesLoad(), api.liveSourcesLoad(), api.historyLoad(),
          api.favoritesLoad(), api.settingsLoad(),
        ]);
        setSitesState(s || []);
        setLiveSourcesState(ls || []);
        setHistory(h || []);
        setFavorites(fav || []);
        if (cfg) setSettingsState({ ...DEFAULT_SETTINGS, ...cfg });
      } catch (e) {
        console.error("加载存储失败", e);
      }
    })();
  }, []);

  const setSites = useCallback((s: Site[]) => {
    setSitesState(s);
    api.sitesSave(s).catch(console.error);
  }, []);
  const setLiveSources = useCallback((s: LiveSource[]) => {
    setLiveSourcesState(s);
    api.liveSourcesSave(s).catch(console.error);
  }, []);
  const setSettings = useCallback((s: Settings) => {
    setSettingsState(s);
    api.settingsSave(s).catch(console.error);
  }, []);

  const push = useCallback((r: Route) => setStack((s) => [...s, r]), []);
  const pop = useCallback(() => setStack((s) => s.slice(0, -1)), []);
  const popToRoot = useCallback(() => setStack([]), []);

  const addHistory = useCallback(async (item: HistoryItem) => {
    try { setHistoryState(await api.historyAdd(item)); } catch (e) { console.error(e); }
  }, []);
  const setHistory = useCallback((v: HistoryItem[]) => {
    setHistoryState(v);
    api.historySave(v).catch(console.error);
  }, []);
  const clearHistory = useCallback(async () => {
    try { await api.historyClear(); setHistoryState([]); } catch (e) { console.error(e); }
  }, []);
  const setFavorites = useCallback((v: HistoryItem[]) => {
    setFavoritesState(v);
    api.favoritesSave(v).catch(console.error);
  }, []);
  const toggleFavorite = useCallback(async (item: HistoryItem) => {
    const exists = favorites.some((f) => f.key === item.key);
    const next = exists ? favorites.filter((f) => f.key !== item.key) : [item, ...favorites];
    setFavorites(next);
    try { await api.favoritesSave(next); } catch (e) { console.error(e); }
  }, [favorites]);

  const requestSearch = useCallback((kw: string) => {
    setSearchKeyword(kw);
    setStack([]);
    setTab("search");
  }, []);

  // 站点就绪后初始化蜘蛛桥（有 jar 站点才需要 JVM）。
  useEffect(() => {
    if (sites.length === 0) return;
    let cancelled = false;
    (async () => {
      try {
        setBridgeStatus("启动 JVM 蜘蛛桥…");
        await api.spiderInit(sites);
        if (!cancelled) { setBridgeReady(true); setBridgeStatus("就绪"); }
      } catch (e) {
        if (!cancelled) setBridgeStatus("失败: " + String(e).slice(0, 60));
      }
    })();
    return () => { cancelled = true; };
  }, [sites.length]);

  return (
    <Ctx.Provider value={{
      tab, setTab, stack, push, pop, popToRoot,
      sites, setSites, liveSources, setLiveSources,
      history, addHistory, setHistory, clearHistory, favorites, setFavorites, toggleFavorite,
      settings, setSettings, searchKeyword, requestSearch,
      bridgeReady, bridgeStatus,
    }}>
      {children}
    </Ctx.Provider>
  );
}

export function useApp(): AppCtx {
  const c = useContext(Ctx);
  if (!c) throw new Error("useApp 必须在 AppProvider 内使用");
  return c;
}
