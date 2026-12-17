import type { Vod } from "../api/types";

export function VodGrid({ list, onOpen }: { list: Vod[]; onOpen: (v: Vod) => void }) {
  if (!list || list.length === 0) return <div className="empty">暂无内容</div>;
  return (
    <div className="grid">
      {list.map((v, i) => (
        <div key={(v.id || v.name) + i} className="vod-card" onClick={() => onOpen(v)}>
          {v.pic ? (
            <img className="vod-pic" src={v.pic} alt={v.name} loading="lazy"
              onError={(e) => { (e.target as HTMLImageElement).style.opacity = "0"; }} />
          ) : (
            <div className="vod-pic" style={{ display: "flex", alignItems: "center", justifyContent: "center", fontSize: 32 }}>
              ◫
            </div>
          )}
          <div className="vod-name" title={v.name}>{v.name || "未命名"}</div>
          {v.remarks && <div className="vod-remarks">{v.remarks}</div>}
        </div>
      ))}
    </div>
  );
}
