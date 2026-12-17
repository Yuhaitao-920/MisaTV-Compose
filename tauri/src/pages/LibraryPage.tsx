import { useApp } from "../state";
import { IClose } from "../components/Icon";

export default function LibraryPage() {
  const { history, favorites, clearHistory, setTab } = useApp();

  return (
    <div className="page">
      <div className="page-title">追片</div>

      <div style={{ marginBottom: 28 }}>
        <div style={{ display: "flex", alignItems: "center", marginBottom: 12 }}>
          <div style={{ fontSize: 16, flex: 1 }}>我的收藏（{favorites.length}）</div>
        </div>
        {favorites.length === 0 ? <div className="empty" style={{ padding: 24 }}>暂无收藏</div> : (
          <div className="grid" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(140px, 1fr))" }}>
            {favorites.map((f) => (
              <div key={f.key} className="card vod-card" style={{ padding: 10 }}
                onClick={() => setTab("home")}>
                {f.pic && <img className="vod-pic" src={f.pic} alt="" />}
                <div className="vod-name">{f.title}</div>
              </div>
            ))}
          </div>
        )}
      </div>

      <div>
        <div style={{ display: "flex", alignItems: "center", marginBottom: 12 }}>
          <div style={{ fontSize: 16, flex: 1 }}>观看历史（{history.length}）</div>
          <button className="btn-ghost" onClick={() => clearHistory()}><IClose size={14} /> 清空</button>
        </div>
        {history.length === 0 ? <div className="empty" style={{ padding: 24 }}>暂无历史</div> : (
          <div className="grid" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(140px, 1fr))" }}>
            {history.map((h) => (
              <div key={h.key} className="card vod-card" style={{ padding: 10 }}
                onClick={() => setTab("home")}>
                {h.pic && <img className="vod-pic" src={h.pic} alt="" />}
                <div className="vod-name">{h.title}</div>
                <div className="vod-remarks">{new Date(h.ts).toLocaleString()}</div>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
