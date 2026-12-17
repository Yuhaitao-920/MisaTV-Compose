import { useEffect, useState } from "react";
import { useApp } from "../state";
import { loadCategory } from "../api/spiderApi";
import type { Site, Vod, CategoryResult } from "../api/types";
import { VodGrid } from "../components/VodGrid";
import { IBack } from "../components/Icon";

export function CategoryPage({ site, name, typeId }: { site: Site; name: string; typeId: string }) {
  const { pop, push } = useApp();
  const [data, setData] = useState<CategoryResult | null>(null);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    loadCategory(site, typeId, String(page))
      .then((r) => { if (alive) setData(r); })
      .catch((e) => console.error("分类加载失败", e))
      .finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, [site.key, typeId, page]);

  return (
    <div className="page">
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 18 }}>
        <button className="btn-ghost" onClick={pop}><IBack size={18} /> 返回</button>
        <div className="page-title" style={{ margin: 0, flex: 1 }}>{name}</div>
        <button className="btn-ghost" disabled={page <= 1} onClick={() => setPage((p) => Math.max(1, p - 1))}>上一页</button>
        <span style={{ color: "var(--text-muted)" }}>{page}{data ? ` / ${data.pagecount || 1}` : ""}</span>
        <button className="btn-ghost" onClick={() => setPage((p) => p + 1)}>下一页</button>
      </div>
      {loading && <div className="loading"><div className="spinner" />加载中…</div>}
      {!loading && data && (
        <VodGrid list={data.list} onOpen={(vod: Vod) => push({ kind: "detail", site, vod })} />
      )}
    </div>
  );
}
