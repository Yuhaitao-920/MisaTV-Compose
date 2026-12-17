import { useEffect, useMemo, useState } from "react";
import { useApp } from "../state";
import { loadHome, loadCategory, search } from "../api/spiderApi";
import { siteDisplayName } from "../api/types";
import type { Site, CategoryResult, Vod } from "../api/types";
import { VodGrid } from "../components/VodGrid";
import { IRefresh, IChevron, IClose, ISearch, IAdd } from "../components/Icon";

export default function HomePage() {
  const { sites, bridgeReady, bridgeStatus, push, setTab } = useApp();
  const [siteIdx, setSiteIdx] = useState(0);
  const [data, setData] = useState<CategoryResult | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [cat, setCat] = useState("");
  const [pickerOpen, setPickerOpen] = useState(false);
  const [siteKeyword, setSiteKeyword] = useState("");

  const site: Site | undefined = sites[siteIdx];

  const load = async (targetSite: Site, categoryId = "") => {
    if (!bridgeReady) return;
    setLoading(true); setError("");
    try {
      const r = categoryId
        ? await loadCategory(targetSite, categoryId)
        : await loadHome(targetSite);
      setData(r);
    } catch (e) {
      setError(String(e).slice(0, 120));
    } finally { setLoading(false); }
  };

  useEffect(() => {
    if (bridgeReady && site) load(site);
  }, [bridgeReady, siteIdx, site?.key]);

  const filteredSites = useMemo(() => {
    const kw = siteKeyword.trim().toLowerCase();
    if (!kw) return sites;
    return sites.filter((s) =>
      siteDisplayName(s).toLowerCase().includes(kw) || s.key.toLowerCase().includes(kw));
  }, [sites, siteKeyword]);

  const pickSite = (i: number) => {
    setSiteIdx(i); setCat(""); setSiteKeyword(""); setPickerOpen(false);
  };

  const siteSearch = async () => {
    if (!site || !siteKeyword.trim() || !bridgeReady) return;
    setLoading(true); setError("");
    try {
      const list: Vod[] = await search(site, siteKeyword.trim(), false);
      setData({ list, categories: [], page: 1, pagecount: 1 });
      setCat("");
      setPickerOpen(false);
    } catch (e) {
      setError(String(e).slice(0, 120));
    } finally { setLoading(false); }
  };

  if (sites.length === 0) {
    return (
      <div className="page">
        <div className="page-title">首页</div>
        <div className="empty">
          <div style={{ fontSize: 40, marginBottom: 12 }}>◧</div>
          <div>还没有配置站点</div>
          <div style={{ marginTop: 8, color: "var(--primary)" }}>去「功能 → 导入源」添加订阅</div>
        </div>
      </div>
    );
  }

  return (
    <div className="page">
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 12 }}>
        <div className="page-title" style={{ margin: 0, flex: 1 }}>首页</div>
        <button className="btn-ghost" onClick={() => site && load(site, cat)} title="刷新">
          <IRefresh size={16} /> 刷新
        </button>
      </div>

      {/* 站点条：当前站点 + 切换站点（可点开），对齐上游 UpstreamSiteBar */}
      <div className="site-bar">
        <div className="site-bar-current" title={siteDisplayName(site)}>
          <span className="site-dot" />
          <span className="site-bar-name">{siteDisplayName(site)}</span>
          <span className="site-bar-count">{sites.length} 站</span>
        </div>
        <div className="site-bar-search">
          <ISearch size={14} />
          <input
            value={siteKeyword}
            onChange={(e) => setSiteKeyword(e.target.value)}
            onKeyDown={(e) => { if (e.key === "Enter") siteSearch(); }}
            placeholder="站内搜索 / 过滤站点"
          />
        </div>
        <button className="site-switch-btn" onClick={() => setPickerOpen((v) => !v)}>
          切换站点 <span className={pickerOpen ? "chev-open" : ""}><IChevron size={14} /></span>
        </button>
      </div>

      {/* 站点选择器：点开后显示，带搜索过滤、当前站点高亮；选中即收起 */}
      {pickerOpen && (
        <div className="site-picker">
          <div className="site-picker-head">
            <span>可用站点 · {filteredSites.length}</span>
            <button className="btn-ghost" style={{ padding: "4px 10px" }}
              onClick={() => { setPickerOpen(false); setTab("features"); }}>
              <IAdd size={13} /> 导入
            </button>
            <button className="site-picker-close" onClick={() => setPickerOpen(false)} title="收起">
              <IClose size={15} />
            </button>
          </div>
          <div className="site-picker-list">
            {filteredSites.length === 0 && (
              <div className="empty" style={{ padding: 24 }}>没有匹配的站点</div>
            )}
            {filteredSites.map((s) => {
              const idx = sites.indexOf(s);
              const active = idx === siteIdx;
              return (
                <button key={s.key + idx}
                  className={active ? "site-picker-item active" : "site-picker-item"}
                  onClick={() => pickSite(idx)}>
                  <span className="site-picker-name">{siteDisplayName(s)}</span>
                  <span className="site-picker-kind">{s.jar ? "JAR 蜘蛛" : "在线源"}</span>
                  {active && <span className="site-picker-check">✓</span>}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {/* 分类 */}
      {data && data.categories.length > 0 && (
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap", margin: "12px 0 18px" }}>
          <button className={!cat ? "tag tag-primary" : "tag"} style={{ padding: "5px 12px", cursor: "pointer" }}
            onClick={() => { setCat(""); site && load(site); }}>全部</button>
          {data.categories.map((c) => (
            <button key={c.typeId} className={cat === c.typeId ? "tag tag-primary" : "tag"}
              style={{ padding: "5px 12px", cursor: "pointer" }}
              onClick={() => { setCat(c.typeId); site && load(site, c.typeId); }}>
              {c.typeName}
            </button>
          ))}
        </div>
      )}

      {loading && <div className="loading"><div className="spinner" />正在解析 {siteDisplayName(site!)}…</div>}
      {error && <div className="empty" style={{ color: "var(--live)" }}>加载失败：{error}</div>}
      {!loading && !error && data && <VodGrid list={data.list} onOpen={(vod) => push({ kind: "detail", site: site!, vod })} />}
      {!loading && !bridgeReady && <div className="loading">解析引擎状态：{bridgeStatus}</div>}
    </div>
  );
}
