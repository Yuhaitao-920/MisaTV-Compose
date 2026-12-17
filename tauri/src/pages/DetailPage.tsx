import { useEffect, useState } from "react";
import { useApp } from "../state";
import { loadDetail, parseEpisodes } from "../api/spiderApi";
import type { Site, Vod } from "../api/types";
import { IBack, IPlay, IStar, IStarBorder } from "../components/Icon";

export function DetailPage({ site, vod }: { site: Site; vod: Vod }) {
  const { pop, push, addHistory, favorites, toggleFavorite } = useApp();
  const [detail, setDetail] = useState<Vod>(vod);
  const [loading, setLoading] = useState(true);
  const [flagIdx, setFlagIdx] = useState(0);
  const groups = parseEpisodes(detail);

  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const d = await loadDetail(site, vod.id);
        if (alive && d) setDetail(d);
      } catch (e) { console.error("详情加载失败", e); }
      finally { if (alive) setLoading(false); }
    })();
    addHistory({ key: site.key + ":" + vod.id, site: site.key, title: vod.name, pic: vod.pic, playId: vod.id, flag: "", ts: Date.now() });
    return () => { alive = false; };
  }, [site.key, vod.id]);

  const group = groups[flagIdx];
  const isFav = favorites.some((f) => f.key === site.key + ":" + vod.id);

  const playEp = (epUrl: string, epIndex: number, epName: string) => {
    push({
      kind: "player", site, vod: detail,
      flag: group?.flag || "", playId: epUrl, epIndex,
      title: `${detail.name} · ${epName}`,
    });
  };

  return (
    <div className="page">
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: 20 }}>
        <button className="btn-ghost" onClick={pop}><IBack size={18} /> 返回</button>
        <div className="page-title" style={{ margin: 0, flex: 1 }}>{detail.name || site.name}</div>
        <button className="btn-ghost" onClick={() => toggleFavorite({
          key: site.key + ":" + vod.id, site: site.key, title: detail.name,
          pic: detail.pic, playId: vod.id, flag: "", ts: Date.now(),
        })}>{isFav ? <IStar size={18} /> : <IStarBorder size={18} />}</button>
      </div>

      <div className="detail-hero">
        {detail.pic && <img className="detail-pic" src={detail.pic} alt="" />}
        <div className="detail-info">
          <div className="detail-title">{detail.name}</div>
          <div className="detail-meta">
            {detail.year && <div>年份：{detail.year}</div>}
            {detail.area && <div>地区：{detail.area}</div>}
            {detail.vodType && <div>类型：{detail.vodType}</div>}
            {detail.actor && <div>主演：{detail.actor}</div>}
            {detail.director && <div>导演：{detail.director}</div>}
          </div>
          {detail.description && <div className="detail-desc">{detail.description}</div>}
          {group && group.episodes.length > 0 && (
            <button className="btn" style={{ marginTop: 16 }}
              onClick={() => playEp(group.episodes[0].url, 0, group.episodes[0].name)}>
              <IPlay size={16} /> 立即播放
            </button>
          )}
        </div>
      </div>

      {loading && <div className="loading"><div className="spinner" />加载详情…</div>}

      {groups.length > 1 && (
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 14 }}>
          {groups.map((g, i) => (
            <button key={g.flag} className={i === flagIdx ? "btn" : "btn-ghost"}
              style={{ padding: "6px 14px" }} onClick={() => setFlagIdx(i)}>{g.flag}</button>
          ))}
        </div>
      )}

      {group && (
        <>
          <div className="page-title" style={{ fontSize: 16 }}>选集（{group.episodes.length}）</div>
          <div className="ep-grid">
            {group.episodes.map((ep, i) => (
              <button key={i} className="ep-btn" title={ep.name} onClick={() => playEp(ep.url, i, ep.name)}>
                {ep.name || `第${i + 1}集`}
              </button>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
