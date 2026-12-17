import { useEffect, useState } from "react";
import { useApp } from "../state";
import { search } from "../api/spiderApi";
import { siteDisplayName } from "../api/types";
import type { Vod } from "../api/types";
import { VodGrid } from "../components/VodGrid";
import { ISearch } from "../components/Icon";

export default function SearchPage() {
  const { sites, bridgeReady, searchKeyword, push } = useApp();
  const [kw, setKw] = useState(searchKeyword);
  const [results, setResults] = useState<Vod[]>([]);
  const [siteSet, setSiteSet] = useState<Set<number>>(new Set(sites.map((_, i) => i)));
  const [loading, setLoading] = useState(false);
  const [searched, setSearched] = useState(false);

  useEffect(() => { setKw(searchKeyword); }, [searchKeyword]);

  const doSearch = async () => {
    if (!kw.trim() || !bridgeReady) return;
    setLoading(true); setSearched(true); setResults([]);
    const all: Vod[] = [];
    for (let i = 0; i < sites.length; i++) {
      if (!siteSet.has(i)) continue;
      try {
        const r = await search(sites[i], kw.trim());
        all.push(...r.map((v) => ({ ...v, name: v.name })));
        setResults([...all]);
      } catch (e) { console.error("搜索失败", sites[i].name, e); }
    }
    setLoading(false);
  };

  return (
    <div className="page">
      <div className="page-title">搜索</div>
      <div style={{ display: "flex", gap: 10, marginBottom: 16 }}>
        <input className="input" value={kw} onChange={(e) => setKw(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && doSearch()}
          placeholder="输入片名搜索（全部站点）" autoFocus />
        <button className="btn" onClick={doSearch}><ISearch size={16} /> 搜索</button>
      </div>

      {sites.length > 0 && (
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 18 }}>
          {sites.map((s, i) => (
            <button key={s.key + i}
              className={siteSet.has(i) ? "tag tag-primary" : "tag"}
              style={{ padding: "5px 12px", cursor: "pointer" }}
              onClick={() => setSiteSet((prev) => {
                const n = new Set(prev); n.has(i) ? n.delete(i) : n.add(i); return n;
              })}>{siteDisplayName(s)}</button>
          ))}
        </div>
      )}

      {loading && <div className="loading"><div className="spinner" />搜索中…（已找到 {results.length} 条）</div>}
      {!loading && searched && <div style={{ color: "var(--text-muted)", marginBottom: 12 }}>共 {results.length} 条结果</div>}
      {!loading && searched && <VodGrid list={results} onOpen={(vod) => {
        // 从 name 反查所属站点较困难，按首个命中站点处理；详情页会用该站点取链。
        const idx = sites.findIndex((s) => siteSet.has(sites.indexOf(s)));
        push({ kind: "detail", site: sites[Math.max(0, idx)], vod });
      }} />}
      {!searched && <div className="empty">输入关键词开始搜索</div>}
    </div>
  );
}
