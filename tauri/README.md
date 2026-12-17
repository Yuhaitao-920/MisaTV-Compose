# MisaTV Desktop · Tauri 2 版

> 本目录是 [MisaTV-Compose](https://github.com/Yuhaitao-920/MisaTV-Compose) 统一仓库的 `tauri/` 子目录，
> 与 `app/`（安卓 Kotlin）、`desktop/`（Kotlin Compose 桌面版）并列。

按上游 MisaTV 1:1 复刻的 Windows 桌面版。目标：**极小包 + 秒开**。
架构：Tauri 2（Rust 后端 + WebView2） + React/TypeScript 前端 + JVM 蜘蛛桥 + 内置 libVLC 兜底。

## 为什么选 Tauri 2

- Compose Desktop 版 v29 便携包约 302MB（完整 JRE + 全量 VLC + 全量图标 + 蜘蛛桥依赖）。
- 蜘蛛桥必须带 JVM（约 120MB，不可省），这是包体下限。
- Tauri 主程序仅约 6.7MB，UI 层用系统 WebView2，无需打包 Chromium/JRE，启动更快。

## 目录结构

```
src-tauri/src/        Rust 后端
  lib.rs              Tauri commands 注册 + AppState + 退出清理
  spider.rs           JVM 蜘蛛桥（stdin/stdout JSON-RPC）
  jvm_runtime.rs      资源释放 / JRE 定位 / classpath
  models.rs paths.rs store.rs live.rs content.rs
  vlc.rs              内置 libVLC 兜底播放器
  sys.rs              路径 / 日志 / 视频扫描 / 配置备份 / Cookie
src/                  React 前端
  api/                invoke 封装（bridge.ts）、高层蜘蛛 API、类型
  state.tsx           全局状态（对齐 Kotlin AppState）
  pages/              全部页面（含 ToolPages / SettingsSubPages）
  components/         Icon / VodGrid / VideoPlayer
src-tauri/resources/  内置运行时
  jvm/                JVM 蜘蛛桥 jars（82MB / 60 jars）
  vlc/                内置 libVLC 3.0.21（裁剪后约 97MB，NSIS 压缩后约 40-50MB）
```

## 播放器策略（重要）

WebView2 只能内嵌播放 mp4/webm（原生 `<video>`）与 m3u8（hls.js）。因此：

- **m3u8** → `hls.js`（`VideoPlayer.tsx`，`xhrSetup` 注入 Referer/UA）。
- **mp4/webm** → 原生 `<video>`。
- **mkv/ts/flv / 需鉴权 headers 的特殊流** → 前端播放失败时显示「用内置播放器打开」，
  调用 `vlc_launch` 由内置 `vlc.exe` 独立窗口播放（插件随包分发，`VLC_PLUGIN_PATH` 指向内置目录）。

libVLC 裁剪规则：保留 codec/demux/packetizer/mux/stream_out/access_output/access(13个)/audio_*/video_*/spu/text_renderer/misc/keystore；
删除 locale/gui/lua/meta_engine/visualization/services_discovery/video_splitter/control/logger/hrtfs、vlc.exe 之外的 axvlc/npvlc。

## 页面清单（全部为真实实现）

- 主 Tab（6）：首页 / 搜索 / 直播 / 追片 / 功能 / 设置。
- 二级：详情、分类浏览、点播播放、直播播放。
- 工具页（16，功能页进入）：本地媒体库、下载任务、视频下载、同步/一起看、一起看房间、
  WebDAV 浏览、网盘登录、订阅管理、内容过滤、运行日志、关于、文件夹浏览、分享推送、
  配置管理、网页嗅探、蜘蛛调试。
- 设置子页（11，设置→高级进入）：播放设置、外观设置、站点管理、观看历史、我的收藏、
  直播 UA 规则、EPG 节目单、跳过片头片尾、TVBus 跨端、老板键。

## 回家编译电脑版（新电脑从零开始）

源码仓库按上游模式只含源码与配置（约几百 KB），223MB 运行时资源走便携包分发。
新电脑完整步骤：

```bash
# 1. 装环境：Node 18+ / Rust 1.77+ / WebView2（Win10/11 自带）
# 2. 拉源码
git clone https://github.com/Yuhaitao-920/MisaTV-Compose.git
cd MisaTV-Compose/tauri

# 3. 补运行时资源：从 MisaTV-Tauri-便携版-v1.zip 解压出
#    "MisaTV Tauri/resources/"，把 jvm/ 和 vlc/ 拷到
#    src-tauri/resources/ 下（详见该目录 README.md）

# 4. 安装前端依赖 + 编译
npm install
npm run tauri -- build          # 出安装包（网络通畅时 msi/nsis）
npm run tauri -- build --no-bundle   # 或只编译验证，不打包
```

常见问题：
- **打包卡在下载 WiX**：网络不通时改用便携版手工组装（exe + resources 同级），见下文「交付物」。
- **缺 resources 也能 `npm run tauri -- dev` 调 UI**，但蜘蛛桥/兜底播放会失效。
- 编译产物 `src-tauri/target/`、依赖 `node_modules/`、运行时 `data/` 均已被 `.gitignore` 排除，不会上传。

## 接续开发须知

1. **构建**：`npm install && npm run tauri -- build`（需要 Rust 1.77+、Node 18+、WebView2）。
   仅验证编译用 `npm run build && npm run tauri -- build --no-bundle`。
2. **蜘蛛桥**：`spider_init(sites)` 在有 jar 站点时启动 JVM；`spider_call` 走 JSON-RPC。
   桥未就绪时首页会显示状态提示。站点变化会自动重初始化。
3. **内置资源定位**：dev 用 `src-tauri/resources`；打包后从 exe 同级 `resources/` 读取
   （`jvm_runtime.rs::resource_dir`）。修改资源后需重新打包。
4. **播放器**：改播放逻辑优先看 `VideoPlayer.tsx`；libVLC 兜底看 `vlc.rs` 与
   `PlayerPage`/`LivePlayerPage` 的错误分支。hls.js 用 `xhrSetup` 而非 `httpHeaders`（1.x API）。
5. **settings 增字段**：需同时改 Rust `store.rs::Settings` 与 TS `api/types.ts::Settings`，
   并补 `DEFAULT_SETTINGS`（state.tsx）。serde 均有 `#[serde(default)]`，旧配置兼容。
6. **Compose 版**：另一条产品线在 `../MisaTV-Compose`，v30 已瘦身并 CI 成功。
   当前主推 Tauri 版；Compose 版保留为对照。
7. **已知取舍**：WebView2 无法直接渲染 libVLC 帧；特殊格式走独立 VLC 窗口，非内嵌叠加。
   WebView 浏览器安全策略会拒绝覆盖 `User-Agent`/`Referer` 头，`xhrSetup` 里的 try/catch 会忽略。

## 内置 JRE 与打包

- `resources/jvm/jre/` 是 jlink 精简 JRE 17（44MB），由 JDK17 `--add-modules
  java.base,java.desktop,java.instrument,java.management,java.net.http,java.sql,jdk.crypto.ec,jdk.unsupported
  --strip-debug --no-man-pages --compress=2` 生成。已用完整 classpath 验证 SpiderHost 可加载。
- `jvm_runtime.rs::find_java` 会查 `resources/jvm/jre/bin/java.exe`（打包后随 resources 分发）。
- **msi/nsis 打包在本机卡住**：Tauri CLI 需联网从 GitHub 下载 WiX 3.14 工具链，网络不通。
  交付改用**便携版 zip**（与主程序 exe + resources 手工组装），冒烟测试已验证窗口正常启动。
  若在网络通畅的机器上可执行 `npm run tauri -- build` 生成 msi/nsis 安装包。

## 交付物（便携版 v1）

- 文件：`../MisaTV-Tauri-便携版-v1.zip`（151.7 MB，654 个条目，CRC 校验通过）。
- 内容：`MisaTV Tauri/misatv-tauri.exe`（6.9MB） + `resources/`（jvm 82MB jars + jre 44MB + vlc 97MB）。
- 用法：解压后双击 `misatv-tauri.exe`。数据写在 exe 同级 `data/`，免安装。
- MD5：`d80b8835b48480d32245863f2e693d24`
- SHA256：`ce67a58a04fb6ec3ff8af599cb4dbf4d4d565657b34cd71c7902ced2162089a4`
- 体积对比：Compose v29 便携版 302MB → Tauri 便携版 151.7MB（约减半）。

> 本包为 v1 修订版，修复了「加载失败：JVM 桥未启动」及首页站点折叠，详见下方阶段 6。

## 版本记录

- Tauri 阶段 1：项目骨架 + Rust 后端 + 前端核心页面。
- Tauri 阶段 2：JVM 蜘蛛桥、存储、直播解析、HTTP 抓取、Tauri commands。
- Tauri 阶段 3：前端 6 主 Tab + 详情/分类/播放/直播播放页。
- Tauri 阶段 4：hls.js 播放器 + `onTimeUpdate` 进度 + LivePlayer 统一；端到端编译通过。
- Tauri 阶段 5：内置 libVLC 兜底 + 16 工具页 + 11 设置子页 + 设置扩展命令 + 便携版交付。
- Tauri 阶段 6（关键修复，v1 修订版）：
  - **修「加载失败：JVM 桥未启动」根因**：`jvm_runtime.rs::build_classpath()` 只收集 `shims/native/d2j`，漏了 `maven/`，而 `gson-2.10.1.jar` 在 maven 目录 → JVM 启动即 `NoClassDefFoundError: com/google/gson/Gson` 崩溃。已把 `maven` 纳入 classpath（两处循环）。
  - `spider.rs::start()` 的 ping 探针原来只看是否收到应答、不看 `ok`：JVM 崩溃时 stdout 读线程回 `ok=false`，却被误判为就绪 → 前端设 `bridgeReady=true`，后续调用才报误导性的「桥未启动」。现在校验 `ping.ok`，失败则 `start()` 返回真实错误。
  - `lib.rs` 的 AppState 改为 `OnceLock` 惰性初始化（command 接收 `AppHandle` 而非 `State`），不依赖 Tauri `setup` 是否被调用，更健壮。
  - `vite.config.ts` 加 `base: "./"`，前端资源用相对路径，避免自定义协议下绝对路径加载失败。
  - **首页站点折叠（本次用户要求）**：对齐上游 `UpstreamSiteBar`——顶部只显示当前站点+站点数+站内搜索+「切换站点」按钮；点开后弹出站点选择器（带过滤、当前高亮✓、JAR/在线标识、导入入口、收起按钮），选中即收起。不再平铺几十个站点按钮。
  - 构建坑：全量 `cargo clean` 后 rustls 编译偶发卡死 30 分钟，重跑增量编译 6 分钟完成；不要中断中的 `tail -` 缓冲误判为卡死。
