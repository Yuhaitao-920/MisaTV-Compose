import { AppProvider, useApp, type Tab } from "./state";
import { IHome, ISearch, ILive, ILibrary, IFeatures, ISettings } from "./components/Icon";
import HomePage from "./pages/HomePage";
import SearchPage from "./pages/SearchPage";
import LivePage from "./pages/LivePage";
import LibraryPage from "./pages/LibraryPage";
import FeaturesPage from "./pages/FeaturesPage";
import SettingsPage from "./pages/SettingsPage";
import { DetailPage } from "./pages/DetailPage";
import { CategoryPage } from "./pages/CategoryPage";
import { PlayerPage } from "./pages/PlayerPage";
import { LivePlayerPage } from "./pages/LivePlayerPage";
import { ToolPage } from "./pages/ToolPages";
import { SettingsSubPage } from "./pages/SettingsSubPages";
import "./theme.css";

const TABS: Array<{ key: Tab; label: string; icon: React.FC<{ size?: number }> }> = [
  { key: "home", label: "首页", icon: IHome },
  { key: "search", label: "搜索", icon: ISearch },
  { key: "live", label: "直播", icon: ILive },
  { key: "library", label: "追片", icon: ILibrary },
  { key: "features", label: "功能", icon: IFeatures },
  { key: "settings", label: "设置", icon: ISettings },
];

function Shell() {
  const { tab, setTab, stack, bridgeStatus } = useApp();
  const top = stack[stack.length - 1];

  let content: React.ReactNode;
  if (top) {
    switch (top.kind) {
      case "detail": content = <DetailPage site={top.site} vod={top.vod} />; break;
      case "category": content = <CategoryPage site={top.site} name={top.name} typeId={top.typeId} />; break;
      case "player": content = <PlayerPage {...top} />; break;
      case "livePlayer": content = <LivePlayerPage {...top} />; break;
      case "tool": content = <ToolPage tool={top.tool} />; break;
      case "settingsSub": content = <SettingsSubPage sub={top.sub} />; break;
      default: content = <div className="page"><div className="empty">页面开发中</div></div>;
    }
  } else {
    switch (tab) {
      case "home": content = <HomePage />; break;
      case "search": content = <SearchPage />; break;
      case "live": content = <LivePage />; break;
      case "library": content = <LibraryPage />; break;
      case "features": content = <FeaturesPage />; break;
      case "settings": content = <SettingsPage />; break;
    }
  }

  return (
    <div className="app-shell">
      <div className="app-content">{content}</div>
      {!top && (
        <nav className="nav-bar">
          {TABS.map(({ key, label, icon: Icon }) => (
            <button key={key} className={`nav-item ${tab === key ? "active" : ""}`}
              onClick={() => setTab(key)}>
              <Icon size={22} />
              <span>{label}</span>
            </button>
          ))}
        </nav>
      )}
      {bridgeStatus && bridgeStatus !== "就绪" && !top && (
        <div className="toast" style={{ bottom: 70, top: "auto" }}>{bridgeStatus}</div>
      )}
    </div>
  );
}

export default function App() {
  return <AppProvider><Shell /></AppProvider>;
}
