# MisaTV Compose

用 **Kotlin + Jetpack Compose + Media3 ExoPlayer** 实现的 MisaTV 复刻版。界面结构、页面清单与交互以
[`yagami-hue/MisaTV`](https://github.com/yagami-hue/MisaTV) 为准；不包含任何内置影视源或直播源。

## 页面

常规模式（底部玻璃导航栏，6 个主 Tab）：

| Tab | 页面 |
| --- | --- |
| 首页 | 站点切换、今日精选、分类、海报网格、分页、筛选 |
| 搜索 | 关键词搜索、热词、跨站点/单站点搜索 |
| 直播 | 频道分组、频道列表、直播播放 |
| 追片 | 历史、收藏、下载入口 |
| 功能 | 内容过滤、网盘登录、媒体库、同步、下载、Spider、弹幕 |
| 设置 | 订阅导入、站点管理、播放器、外观、沉浸模式、日志、关于 |

二级页面：详情（选集/推荐/收藏）、播放（Media3 控制条/手势/倍速/比例/画中画）、直播播放、
本地媒体库、下载管理、视频下载、同步、DAV 浏览、订阅导入、内容过滤、运行日志、关于、
网盘扫码登录、播放器设置、外观、站点管理。

沉浸观影模式（TV 大屏布局）：左侧焦点导航栏 + 首页/搜索/直播/追片/功能/设置，支持遥控器左右键切换。

## 技术要点

- Media3 ExoPlayer 单例 + MediaSessionService，HLS/DASH/渐进式播放，后台播放与通知控制。
- 播放器手势：左右滑动快进快退、上下滑动调音量、双击 ±10s、点击显隐控制条。
- TVBox / CatVod 订阅解析，JAR / WexGuard 加固壳 Spider 加载（复用上游对齐的反射流程）。
- 所有数据仅保存在本机 SharedPreferences，无账号、无遥测。
- 支持明文 HTTP 订阅（用户自己提供的源）。

## 构建

GitHub Actions 云端构建，无需本地 Android/Flutter 工具链：

```
Actions → Build MisaTV Compose APK → 下载 misatv-compose-arm64 工件
```

## 逐页 1:1 像素还原进度

已按上游 `lib/ui` 的 Dart 源码精读并重写了下列页面的布局参数（配色/圆角/字号/间距/组件结构）：

| 页面 | 还原内容 | 状态 |
| --- | --- | --- |
| 全局主题 | 对角渐变背景、玻璃面板（渐变+边框+22 阴影）、MiSans/雅黑字重 | ✅ |
| 主壳 | 玻璃横条、滑动指示条、填充/线性双图标、缩放动画、EULA | ✅ |
| 首页 | 品牌行、站点胶囊、站点搜索、分类条、188dp 自适应海报网格、页码条 | ✅ |
| 搜索 | 26sp 标题、搜索框、最近搜索 Chips、结果网格 | ✅ |
| 直播 | 分组侧栏、频道网格、线路 Chips | ✅ |
| 功能 | 玻璃卡片列表（图标+标题+状态+开关） | ✅ |
| 设置 | 三分页（内容/播放/账号）、Section 玻璃卡片 | ✅ |
| 详情 | 背景大图+渐变蒙层、210dp 海报、34sp 标题、MetaPill、选集、推荐 | ✅ |
| 追片 | 历史/收藏分段 Tab+计数、进度条 | ✅ |
| 播放 | 顶栏渐变、中部 72dp 圆形控制、底栏进度+功能组、音量/拖动 HUD、详情浮层、弹幕层、画面比例/倍速/换源 | ✅ |
| 直播播放 | 顶栏、圆形控制、直播红点 headline、频道信息 | ✅ |
| 媒体库 | 媒体服务器/本地视频分段、Emby/Jellyfin 配置、文件夹扫描 | ✅ |
| 下载管理 | 汇总卡片、手动下载列表、边播缓存、下载目录 | ✅ |
| 多端同步 | 本机/WebDAV/局域网/设备流转四卡片 | ✅ |
| DAV 浏览 | WebDAV 连接配置 | ✅ |
| 沉浸 TV | 76↔232dp 可展开 Rail、时间、方向键焦点、Hero 大图、横向货架、焦点放大 | ✅ |
| 沉浸子页 | 独立沉浸首页/搜索/直播/追片（大标题+大卡片+焦点高亮） | ✅ |

原「仍在进行」三项已于 v48 补齐：弹幕完整滚动调度（在线源+时间轴排轨）、外挂字幕面板（自绘，非 MDK 内核）、UDP/组播直播解析框架（仅框架、未接真实源实测）。剩余需真实设备侧验证：UDP 组播接真实源、MDK 内核级字幕特效（ASS 内嵌样式目前降级为纯文本）。

## 说明

这是按上游页面逐页 1:1 布局还原的 Kotlin 版本，并非对 Dart 源码的逐行翻译；核心页面布局已对齐，深度交互仍在持续补齐。软件仅供个人学习与技术研究使用。

## 接续开发须知（换电脑 / 新会话请先读这一节）

本文件随代码保存在仓库里，任何电脑拉下代码后都能读到。新会话接手时请按此节恢复上下文，不必依赖旧对话记录。

### 目标与工作方式
- 用户要求：后续所有问题修复都以 https://github.com/yagami-hue/MisaTV 上游实现为准，对照上游修复，最终交付一个"能用的 APP"。
- 用户偏好：发截图 + 简短中文描述反馈 UI/加载问题；期望定位根因并直接交付修好的 APK；构建全程走 GitHub Actions 云端，零本地工具链。
- 反馈流程：用户从 APP「设置 → 运行日志」复制当天日志，或直接贴图。日志写在本机 filesDir/runtime_logs/log-yyyy-MM-dd.txt，保留 15 天。

### 当前交付状态
- **最新 v72（commit 7c35e92 / run 48570476704 success）**：**按上游方案彻底根治海报灰块**。用户 12-10 22:24 日志+截图反馈 v71 装后首页海报仍全灰（片名/评分正常）。分析发现 `🐮【更新日期:20261208】🐮` 站点的剧集（云初令/后会友期/第二个信号等）来自 `tv_hot` 榜，图片在 `pic.normal/large`（`img3.doubanio.com/view/photo/s_ratio_poster/...`），实测该精确 URL 无 Referer→418、带 Referer→200/26KB，说明 Referer 值本身没错。真机上 v71 全局 header 仍失效，改用**上游 `local_relay` 的 `/img` 中继口径**：新增 `spider/ImageRelay.kt`，独立固定端口 **18188** 的本机 HTTP 服务，`/img?u=<编码原图URL>&ref=<referer>` 用 OkHttp 带桌面 UA + Referer 回源、内存缓存 400 张。`Application.onCreate` 启动中继。图片 URL 在 3 处统一经 `ImageRelay.wrap()` 改写：①`VodParser.parseVod`（首页/详情/搜索/追片全部 Vod）、②`DoubanApi.parseRecs`（相关推荐海报）、③`PosterCard.imageModel`（覆盖旧持久缓存里的原始 doubanio URL）。wrap 幂等（中继地址 host=127.0.0.1 原样返回）。v71 全局/组件 header 保留作双保险。**关键教训**：①上游不用「给 Coil 加 header」而用「本机 `/img` 中继统一补 Referer」——真机更可靠，且不依赖图片组件是否支持自定义 header；②中继要用独立固定端口，与 `LocalSpiderProxy` 的随机取流端口分开，普通 http 站点豆瓣图在 spider 未加载时也能显示、写进缓存的 URL 重启后仍有效；③豆瓣剧集榜图片在 `pic.normal/large` 而非电影榜的 `cover.url`，排查时看对接口。交付 `MisaTV-Compose-v72.apk`：23,486,590 bytes / 778 entries / md5 `cd04ca9d`，ImageRelay+18188 在 dex 确认。
- **v71（commit 446a27d / run 48540799330 success）**：修复**首页海报全部加载成灰块**。用户 12-10 18:47 日志显示 spider 数据完全正常（首页 `dataLen=11335`、详情 `dataLen=56092`、豆瓣推荐 `rec=200/9339->12`），截图里卡片有「评分：X」文字但海报是灰渐变——即图片 URL 存在、但加载失败。实测豆瓣 CDN `img3.doubanio.com/view/photo/m_ratio_poster/public/p2937801208.jpg`：无 Referer → **HTTP 418**，带 `Referer: https://www.douban.com/` → **200/73KB**（m.douban.com Referer 也 200）。v70b 只在 `PosterCard` 组件用 `ImageRequest.addHeader` 兜底，覆盖不到详情页背景/海报、追片页、沉浸页等其它 AsyncImage 入口。**v71 修复**（`MisaApplication.kt` 单文件）：实现 **`coil.ImageLoaderFactory`**（Coil 2.6.0 正确接口，由 coil-compose→coil 2.6.0 传递依赖提供），`newImageLoader()` 里用 OkHttp 拦截器对 host 含 `doubanio.com`/`.douban.com` 的图片统一补 `Referer: https://www.douban.com/` + 桌面 UA，一次覆盖全 App 所有 AsyncImage。保留 v70b 组件级兜底作双保险。经验教训：①**Coil 2.6.0 全局接口是 `coil.ImageLoaderFactory`，不是 1.x 的 `SingletonImageLoaderFactory`**（v70a 用错名编译失败）；②`coil-compose:2.6.0` 传递依赖链里有 `coil:2.6.0`（含 factory/Coil 单例），无需新增 gradle 依赖；③防盗链图片要在**全局网络层**统一补 header，逐个组件补会漏。
- **v70（v70a 编译失败→v70b 修正；commit 192cd2f / run 48525900837 success）**：修复详情页相关推荐/影评卡片**封面不显示**（灰色占位）。用户 v69 日志显示豆瓣数据完全正常（`rec=200/9339->12 review=200/8307->3`，Tab 也出来），但海报全是灰渐变。根因实测：豆瓣图片 `img9.doubanio.com/...jpg` **有防盗链**——无 Referer 请求返回 **418**，带 `Referer: https://www.douban.com/` 返回 200/94KB；Coil 默认请求不带 Referer，全部被拒。**v70a 教训**：尝试在 `MisaApplication` 实现 `coil.SingletonImageLoaderFactory` 全局补 Referer，**Coil 2.6.0 无此接口，编译失败**（Unresolved reference）→ 已回退。**v70b 修复**（`ui/Widgets.kt` 的 `PosterCard`，仅 1 文件）：`LocalContext` + `remember(vod.pic)`，仅当 `vod.pic` 含 `doubanio.com` 时用 `ImageRequest.Builder(ctx).data(url).addHeader("Referer","https://www.douban.com/").addHeader("User-Agent",桌面UA).build()` 作为 AsyncImage model，其它站点海报原样加载。经验教训：**豆瓣图片有 Referer 防盗链（418），Coil 必须用带 header 的 ImageRequest；Coil 2.6.0 没有 SingletonImageLoaderFactory，别用全局方案。**
- **v69（commit f03076b / run 48521455247 success）**：修复「逆天邪神3D」等带画质/版本后缀片名仍「暂无相关推荐」。用户日志 `findSubject miss: name=逆天邪神3D rexxar=200 suggest=200` —— 网络已正常（v68 IO 线程修复生效），但豆瓣正式标题是「逆天邪神」无 3D 后缀；实测 `normalize("逆天邪神3D")`=6 字符 vs 候选 4 字符，比例 0.67 < pickSubject 的 0.75 loose 阈值，而 suggest 对带 3D 片名直接返回空 []。修复（`spider/DoubanApi.kt`，仅 1 文件）：①新增 `cleanTitle()` 剥离结尾的 3D/4K/720p/1080p/HDR/国语/中字/第X季/年番X 等后缀（只剥离结尾、长度<2 停止，避免误伤「3D肉蒲团」这类片名本身）；②`findSubject` 对 `listOf(name, clean).distinct()` 逐个跑 rexxar+suggest 查询，命中即返回；③miss 日志加 `clean=` 字段。经验教训：**订阅片名与豆瓣正式标题常差画质/版本后缀，匹配前先清洗；网络正常但匹配失败时，先看 normalize 后的字符数比与 loose 阈值。**
- **v68（commit 6484a7d / run 48518470857 success）**：修复 v67 仍「暂无相关推荐」的**真正根因**——用户日志铁证 `findSubject miss: name=东大高武学院 year= rexxar=-1 suggest=-1`（两个请求**瞬间**返回 -1，不是 403/空结果）。根因：v66 把豆瓣加载从 `loadRecommendations()`（内部 `withContext(Dispatchers.IO)`）改成在 `LaunchedEffect` 里**直接调用同步** `loadDetailExtra()`，Android 主线程执行 OkHttp 同步请求抛 `NetworkOnMainThreadException`，被 `catch (Exception)` 吞成 -1。修复（`ui/DetailPage.kt` + `spider/DoubanApi.kt`，2 文件）：①调用点用 `withContext(Dispatchers.IO)` 包住 `loadDetailExtra()`；②`get()` 的 catch 记录异常类名与消息到 RuntimeLog。v67 的 rexxar 优先 + movie/tv 回退保留。
- **v67（代码 commit 8481b8d / run 48514411630 success，文档 API commit 2fd6f02）**：修复详情页豆瓣区「暂无相关推荐 / 没有影评 Tab」。**根因**：用户片子「东大高武学院」在豆瓣实际是剧集（rexxar uri=`douban://douban.com/tv/37647694`），但 `subject_suggest` 把它标成 `type=movie`；v65 的 `findSubject` 是 suggest 优先，于是先请求 `/movie/37647694/...`（豆瓣 301 跳 `/tv/`），且 `loadDetailExtra` 第一轮拿空就 `return null`，**没有回退到 `/tv/`**。实测 `/tv/37647694/recommendations` 有 12 条推荐、`/tv/.../reviews` 有影评。修复（`spider/DoubanApi.kt`，仅 1 文件）：①`findSubject` 改为 **rexxar search 优先**（uri 里的 /tv/ 或 /movie/ 才是准确类型），suggest 降为兜底；②`loadDetailExtra` 空结果改 `continue` 试另一类型，不再提前 return；③补 RuntimeLog 诊断（findSubject 命中/未命中、各类型端点 status/body 长度/解析条数），下次可直接从「设置→运行日志」看豆瓣链路。
  - **git 异常提醒**：本机 `git push/fetch` 连续报 SSL EOF / CONNECT 502，v67 改用 GitHub Contents API 提交（先 DoubanApi.kt=8481b8d，再 README.md=2fd6f02）；**本地 commit 6272d6b 与远端分叉但内容等价**，新会话恢复时以远端 main 为准，本地执行一次 `git fetch origin main` 后 `git reset --hard origin/main` 即可（本地工作区已干净、所有改动均在远端）。
- **v66（commit e441db7，run 48507502521 success）**：详情页底部按上游 `_DoubanExtraPanel` 改造——原来「视频 / 相关推荐」两个 Tab 中「视频」是空白的，现在换成**「相关推荐 / 影评」**：顶部加「豆瓣」标题，Tab 按实际数据动态显示（上游有推荐/影评才显示对应 Tab）；「影评」列表对齐上游：标题 2 行 + 摘要 3 行 + 作者 · X.X 星，条目间分隔线，点击弹 AlertDialog 看全文（对齐上游 `_showReview`）。数据层改为一次 `DoubanApi.loadDetailExtra()` 同时取 recommendations + reviews（原来只取 recommendations），复用 6h 缓存与 403/429 熔断。仅改 `ui/DetailPage.kt`。
- **v65（commit 27610b6，run 48503165773）**：详情页「相关推荐」按上游改——原来用 `DemoCatalog` 假数据（截图"星际漫游/2026"占位、海报空）+ 占满屏 `LazyVerticalGrid`，改为**豆瓣 API 真实数据 + 横向滚动卡片墙**（124dp 竖海报 + 年份 + "豆瓣 X.X"评分，复用 PosterCard 1:1 上游样式），点击条目回主界面执行全源搜索（`vm.pendingSearch` + `vm.searchScopeSite=false` + `go("search")`）。新增 `spider/DoubanApi.kt`：按上游 `discover_service.dart` 移植 findSubject（subject_suggest→rexxar search，实测 subject_suggest 恒空、rexxar 可用）+ loadDetailExtra（recommendations/reviews）+ 6h 缓存 + 403/429 熔断；实测豆瓣端点 2026-12 仍可用。编译坑：`Pair.value` 应为 `.second` 已修复（v65b）。
- **v64（上游官方API登录，commit 7431c05，run 48490452732 success）**：**上游对照发现根本性方向错误**——上游 `yagami-hue/MisaTV` 的迅雷登录**根本不用 WebView 网页扫码**，而是 `xunlei_login_dialog.dart` + `services/torrent/xunlei_cloud.dart` 走**官方 API**：账号密码（`v3/login`）→ sessionID 换 token，触发安全验证转 `sendsms`→`smslogin`，或 `refresh_token`→`auth/token`；带固定设备指纹签名（`div101.<deviceId><md5(sha1(...))>`）+ 10 段盐 captcha 盾。**这解释了 v53–v63 网页伪装为何永远失败：网页版在 Android WebView 必被判移动端降级「打开APP」，本来就不该用网页登录。** v64 按上游重写：①新增 `spider/XunleiApi.kt`（完整移植 loginWithPassword/sendSms/loginWithSms/loginWithRefreshToken + 设备签名 + captcha 盾 + sessionID 换 token，产出加固壳凭据 JSON）；②`Repository` 加设备指纹持久化（SharedPreferences，固定复用避免风控）+ 全局 appContext；③`SecondaryPages` 新增 `XunleiLoginPanel`（账号密码/刷新令牌双模式 + 短信验证），thunder 从 WebView 分支切到该面板；④产物凭据走现有 `saveDriveCookie("thunder", token)` 链路自动续播。编译通过、构建成功。经验教训：**遇到反复失败的登录，先逐字对照上游完整实现（含被 import 但快照缺失的服务文件，直接从上游仓库 raw 拉取），别在自己的错误方向上继续打补丁。**
- **v63（commit 94f45ea/2832663，run 48486494329 success）**：v62 装上后日志仍是迅雷 `body len=11 "页面加载中\n打开APP"`，且**完全没有** `fetchThunderDesktopPage OK/failed` 记录——铁证：`shouldInterceptRequest` 在调用 fetch 前就 return 了。用户给出关键线索 `https://pan.xunlei.com/login`。v63 双保险：①迅雷 URL 从 `/` 改 `/login` 专用登录路由；②`shouldInterceptRequest` 放宽、不再强依赖 isForMainFrame；③加 `intercept` 诊断日志。**v63 日志证明拦截成功触发（`sel=quark` 时序竞态）但仍被跳过，最终促使对照上游发现方向性错误 → v64。**
- **v62（commit 0198942，run 48481003059 success）**：v61 装上后日志仍显示迅雷 `body len=38 "打开APP\n在线云盘更舒心..."`，根因是 **v61 的伪装脚本注入时机错了**——`evaluateJavascript` 在 onPageStarted 注入到的是即将销毁的旧文档、onPageFinished 注入时 app.js 已判定完毕，所以 `navigator.userAgentData.mobile` 仍是 true。决定性验证：用桌面请求头拿到的 SSR 里 `state.platform=pc`/`browser=pc`、无任何 sec-ch-ua（页面本身完全正确），node 执行迅雷 `le()` 证明「未伪装→mobi、覆盖 userAgentData.mobile=false→pc」。v62 修复：把 `desktopEnvJs()` 用 `<script>` 标签**直接嵌入拦截返回的 HTML 第一个 `<script>` 之前**（迅雷页面首个 script 在 `<head>` 之前约 113 字节处），随文档第一个执行、早于 app.js；并把 `navigator.userAgentData` 整体替换为 mobile=false 的对象（最强覆盖）+ maxTouchPoints=0。v61 的 onPageStarted/onPageFinished evaluateJavascript 注入保留作补充。经验教训：**覆盖页面运行时环境必须用「嵌入 HTML 正文」保证执行顺序，evaluateJavascript 的 onPageStarted/onPageFinished 时机都不可靠；先 node 验证 le() 判定再改代码，避免瞎试。**
- **v61（commit aceeadb/0470a69）**：按用户新需求「不要二维码，直接网页登录」+ 提供桌面版截图（pan.xunlei.com 桌面确有 PowerShell 扫码登录框）。**v60 的 `_resetSession` 实测无效的根因**：抓包 `pan.xunlei.com` 桌面 UA 返回 256KB 完整页（28 处 login），反查 `app.js` 的 `le()` 判定得到铁证——`platform=pc` 时只要 `sec-ch-ua-mobile=="?1"` 或 `navigator.userAgentData.mobile` 就强制改 `mobi`→降级成 11 字符「打开APP」。**Android WebView 会自动发 `sec-ch-ua-mobile:?1` 且 `navigator.userAgentData.mobile=true`，改 userAgentString 改不掉这两项，这就是 v53–v60 反复失败的真因**。v61 修复（`SecondaryPages.kt`，不碰其它文件）：①新增 `shouldInterceptRequest` 拦截迅雷主文档，用桌面 Client Hints（`sec-ch-ua-mobile:?0`/platform=Windows）+ 桌面 UA 重新请求、SSR 里 `platform:"mobi"` 改写为 pc；②新增 `desktopEnvJs()` 在 onPageStarted/onPageFinished 注入，把 `navigator.userAgentData.mobile` 伪装 false、brands/platform 伪装桌面 Chrome；③删除 v60 的清 Cookie+reload（会把登录态清掉）+ 不再抓二维码，官方页原样显示由用户自己扫码登录；④保留 localStorage token 检测（登录后自动续播）。经验教训：**判定「打开APP vs 登录页」的是 WebView 的 Client Hints（sec-ch-ua-mobile / userAgentData.mobile），不是 UA 字符串、不是 viewport、不是会话；只改 UA 永远无效，必须拦截请求头 + 运行时覆盖 UA-CH。**
- **[旧] v61 详细记录（commit aceeadb，run 48476620763）**：按用户新需求「不要二维码，直接网页登录」+ 提供桌面版截图（pan.xunlei.com 桌面确有 PowerShell 扫码登录框）。**v60 的 `_resetSession` 实测无效的根因**：抓包 `pan.xunlei.com` 桌面 UA 返回 256KB 完整页（28 处 login），反查 `app.js` 的 `le()` 判定得到铁证——`platform=pc` 时只要 `sec-ch-ua-mobile=="?1"` 或 `navigator.userAgentData.mobile` 就强制改 `mobi`→降级成 11 字符「打开APP」。**Android WebView 会自动发 `sec-ch-ua-mobile:?1` 且 `navigator.userAgentData.mobile=true`，改 userAgentString 改不掉这两项，这就是 v53–v60 反复失败的真因**。v61 修复（`SecondaryPages.kt`，不碰其它文件）：①新增 `shouldInterceptRequest` 拦截迅雷主文档，用桌面 Client Hints（`sec-ch-ua-mobile:?0`/platform=Windows）+ 桌面 UA 重新请求、SSR 里 `platform:"mobi"` 改写为 pc；②新增 `desktopEnvJs()` 在 onPageStarted/onPageFinished 注入，把 `navigator.userAgentData.mobile` 伪装 false、brands/platform 伪装桌面 Chrome；③删除 v60 的清 Cookie+reload（会把登录态清掉）+ 不再抓二维码，官方页原样显示由用户自己扫码登录；④保留 localStorage token 检测（登录后自动续播）。经验教训：**判定「打开APP vs 登录页」的是 WebView 的 Client Hints（sec-ch-ua-mobile / userAgentData.mobile），不是 UA 字符串、不是 viewport、不是会话；只改 UA 永远无效，必须拦截请求头 + 运行时覆盖 UA-CH。**
- **v60（commit 2e622b7，run 48473258165 success）**：v59 诊断日志给出铁证——迅雷 `onPageFinished body="页面加载中\n打开APP" len=11`（对比夸克 body 580 字符含完整扫码文案），证明页面加载成功但卡在「打开APP」引导态，根本没渲染登录框，不是白屏/UA/viewport 问题。对照上游 `drive_web_login_dialog.dart` 找到本地一直缺失的关键机制 **`_resetSession`**：首次加载后清所有 Cookie + localStorage 再 reload 一次，让迅雷 SPA 从引导态落到扫码登录态（上游所有网盘登录都靠这一步，本地 v47–v59 从未实现）。修复（`SecondaryPages.kt`）：①加 `sessionResetDone` mutableSet 防死循环，onPageFinished 对 thunder 首次加载按上游顺序 clearCookies→clear storage→reload；②轮询新增 localStorage token 检测（对齐上游 thunder `useLocalStorageToken=true`，扫 `credentials_*/token/auth_token` 里的 access/refresh token，用 `CompletableDeferred`+`withTimeoutOrNull` 安全取异步回调），仅对 thunder；③诊断日志保留。仅改 1 个 kt 文件。关键教训：**上游网盘网页登录的会话重置（clear session + reload）是渲染扫码页的前置条件，之前几版只调 UA/viewport 是隔靴搔痒。**
- **v59（commit eefa306，run 48470266976 success）**：v58 迅雷仍白屏，对照上游 WebView 配置找到真正根因——上游 `drive_web_login_dialog.dart` 用**桌面 UA + `useWideViewPort:true` + `loadWithOverviewMode:true`**，而本地一直是这两个开关 false（设备宽度硬渲染 PC 版页面→挤塌白屏）。v58 改移动 UA 是错方向（偏离上游），已撤销。修复：`DriveCfg` 字段 `useMobileUA`→`wideViewport`，迅雷=true；新增 `applyLoginViewport(settings,cfg)`——wideViewport 站点用桌面 UA + 两开关 true + textZoom=100，其余站点保持设备宽度 + textZoom=130（避免 overview 把夸克等缩成一团）；FilterChip 切换与 WebView factory 两处统一调用。另在 onPageFinished 加 `LoginPage` 诊断日志（记录 title/body 长度/前 80 字），下轮若还白屏可据此区分「页面空 vs 布局挤塌」。仅改 1 个 kt 文件。
- **v58（远端 commit 306ce7a0，run 48467635679 success）**：修复 v57 迅雷白屏首次尝试（移除桌面 viewport 重载 + 移动 UA）——**实测无效**，v59 纠正。修复 v57 迅雷改回网页登录后的**白屏**。根因：`needDesktopVp` 仍含 thunder，注入脚本强制 `width=1220` + `location.reload()`，而 WebView `useWideViewPort=false` 忽略该 meta + 固定桌面 UA，PC 版 SPA 挤在手机宽度里渲染成白屏（实测 pan.xunlei.com 本身 HTTP200、256KB 完整内容，非网络问题；脚本 isolate=false/loginSelectors 空也不破坏页面）。修复：①thunder 从 `needDesktopVp` 移除（不再桌面重载）；②`DriveCfg` 加 `useMobileUA`，迅雷=true；③新增 `MOBILE_UA` + `uaFor(cfg)`，FilterChip 切换与 WebView factory 两处 UA 按站点选择——迅雷用移动 UA 返回移动端登录页，其余沿用桌面 UA。仅改 1 个 kt 文件。附带：日志里 `live.php` 直播源 Source error 属订阅源失效，已由自动换线切到 m3u8 兜底，非代码问题。
- **v57（commit 46abec4，run 48464037100 success）**：按用户截图纠正 v56 的两处副作用。①**直播画面**：v56 把默认 fit 改 ZOOM(2) 导致竖屏 16:9 源被裁成脸部特写、横屏切掉台标边缘（用户反馈「竖屏居中、横屏溢出」）；`LivePlayerPage` 默认 fit 改回 FIT(0)（contain 完整居中不裁剪不溢出），保留底栏比例切换按钮供手动切 ZOOM 铺满。②**迅雷改回网页登录**：从协议登录集合移除 thunder（`useProtocol = setOf("uc","guangya")`），恢复 WebView 官方网页扫码（含桌面 viewport + 二维码居中叠加）；`DriveAuth.xunleiRefresh` 代码保留但 UI 不再走，用户可继续用页面下方 Cookie 兜底。仅改 2 个 kt 文件。
- **v56（commit 38d385e，run 48460621519 success）**：按上游协议根治 v53–v55 一直无效的三家网盘登录 + 直播黑边。①**根因**：UC/迅雷/光鸭网页版在 Android WebView 下只渲染营销页/「打开APP」空白页，**根本没有可抓的二维码**，v47–v55 的「桌面 viewport + JS 抓网页二维码」路线对这三家从原理上无效。②**改为官方授权协议**（新增 `spider/DriveAuth.kt`，对齐上游 `uc_tv_token.dart` / `drive_web_login_dialog.dart` 的 `_startGuangyaDeviceAuth` / `xunlei_cloud.dart`）：UC 调 `open-api-drive.uc.cn/oauth/authorize`（x-pan-tm/x-pan-token SHA256 签名）拿 base64 PNG 二维码→轮询 oauth/code→`api.extscreen.com/ucdrive/token` 兑换；光鸭 POST `account.guangyapan.com/v1/auth/device/code` 拿授权链接→api.qrserver.com 生成二维码→轮询 /v1/auth/token；迅雷用 refreshToken 走 `xluser-ssl.xunlei.com/v1/auth/token`。UI 新增 `ProtocolLoginPanel`，选这三家时不再加载网页，直接显示协议二维码/令牌输入，成功后统一 `saveDriveCookie`+返回横屏播放。夸克/百度/B站/115 仍走原网页登录。③**直播四周黑边**：fit 默认由全局 FIT(0) 改 ZOOM(2)（2.2:1 横屏裁剪铺满、不变形），底部控制栏加比例切换按钮（铺满↔完整）。API 已用 curl 实测 authorize/device-code/qrserver 全部 200 可用。
- **v55（commit fd19bb3，run 48455086171 success）**：合并 v53–v55 三项。①**二维码显示营销图根治**：用户截图揭穿白卡片里是光鸭/迅雷/115/UC 的广告图——v51/v52「最大近正方形元素」启发式把彩色广告当二维码。JS 改「像素本质特征」识别（64×64 采样，彩色占比>12% 直接丢弃），Compose `decodeQrBitmap` 二次校验拒收彩色图；UC/115/迅雷/光鸭注入桌面 viewport（手机宽度下只给营销首页，桌面宽度才渲染带二维码的登录页，对标上游 WebView2）；挖到码后 scrollIntoView 居中兜底。②**直播竖屏切换无效修复**：`forcePortrait` 由 `SCREEN_ORIENTATION_USER`（随传感器，横屏设备不真竖屏）改 `SCREEN_ORIENTATION_PORTRAIT` 强制。③**直播全屏按钮从顶栏移到底部控制栏**（与点播一致，竖屏避开三键栏）。APK `MisaTV-Compose-v55.apk`（23MB）。
- **v52（commit 1cdea97，run 48450430238 success）**：修复 UC/115/迅雷/光鸭网盘二维码不显示。根因是 v51 的「JS 抓 canvas/img→Compose 叠加」只认 canvas+img 且最小 70px，这几家二维码是 SVG / background-image / 同源 iframe / 小尺寸 / 需先点扫码 tab，全漏抓；且 v51 删了上游「网页登录卡片居中」兜底。修复（`SecondaryPages.kt` 的 `scanLoginJs`）：SVG→canvas 转 PNG、background-image 二维码、同源 iframe 递归、放宽尺寸(≥36px)/比例(0.45-2.2)、扩展 qr 选择器与扫码关键词；抓到二维码元素 `scrollIntoView(center)` 兜底（Compose 抽取失败也能看到官方二维码）；恢复上游逐层祖先 flex 居中 `centerLoginCard()`。APK `MisaTV-Compose-v52.apk`（23MB）。
- **v51（commit 604bf94，run 48446995893 success）**：①站点切换持久化（Prefs.selectedSiteKey，冷启动恢复用户所选站点）；②网盘二维码居中二次根治（JS onQr 回调 + Compose 视口正中叠加卡片，弃用网页内 fixed）；③登录后返回横屏（forceLandscape/forcePortrait 统一 + 登录页 onDispose 主动恢复）；④竖屏顶栏 statusBarsPadding 去重叠 + 底部居中「全屏播放」胶囊按钮；⑤横屏「跳过片头片尾」（可配置秒数 + seekTo）；⑥直播全屏切换按钮（横↔竖，居中显示）；⑦追片页按用户截图 1:1 重做（胶囊分段/统计行/搜索+来源筛选/历史卡片带海报与单条删除）。v50（b6a52c3）是其前一版。
- APK 产物在 Actions 工件 `misatv-compose-arm64` 内（本地 APK 不入库）。
- **v48（本轮）：补齐 README「仍在进行」三项中的两项+框架。①弹幕完整移植上游 danmaku 服务栈（Kotlin）：内置 28 个弹幕源清单（默认炊烟袅袅）、`DanmakuService` 搜番剧→展开剧集→拉 B 站 XML/JSON、接口健康冷却、内存缓存；`DanmakuParser` 解析 XML+新版 JSON（mode 映射/字号 clamp/颜色）；`DanmakuLayout.scheduleDanmaku` 按时间轴排轨（滚动/顶部/底部、无空轨丢弃、间距防重叠）；`DanmakuOverlay` Compose Canvas 预排版绘制 + 独立平滑时钟 + 倍速 + 稳定密度抽稀 + 区域/偏移。播放器「弹幕」按钮打开设置面板（开关/字号/速度/透明度/区域/密度/屏蔽词/弹幕源/候选切换），剧集变化时按片名自动搜索加载。②外挂字幕完整移植：assrt（token）+ SubtitleCat（免 token）搜索/下载、zip 解压多条目选择、检索/包缓存；SRT/VTT/ASS 统一解析成 cue，`SubtitleOverlay` 播放器底部自绘（黑边白字、字号跟随 prefs.subtitleSize）。播放器「字幕」按钮打开检索面板（可编辑检索词/token/列表/下载/多条选择/关闭）；播放器设置页加 assrt token 输入；prefs 新增 danmaku_settings_json/subtitle_content/subtitle_name/assrt_token。③UDP 组播直播框架（用户要求只做框架不实测）：`UdpMulticastDataSource`（MulticastSocket 加入组播收 TS）、`PlayerHub.playUdp` 独立播放器 + MIME MPEG-TS，`parseLiveList` 认 `udp://239.x.x.x:port`，离开直播页 stopUdp。**上游没有 UDP 能力（直播只支持 http/m3u8），本项纯新增框架，未接真实源验证。** ④本地代理（LocalSpiderProxy）用户确认已完成，跳过。

- **v47（本轮，推翻 v45 方案）：v45 补齐选择器 + hasContent 仍白屏，用户再截图依然全白。真因是「隐藏祖先链 + 逐层 flex 居中」这套隔离脚本是上游 Windows WebView2 专属，Android WebView 渲染不同会把整页裁空；叠加 overview 缩放把宽页缩成一小团。** 修复：①`scanLoginJs` 彻底改非破坏性——只隐藏广告 banner、点一次「登录→扫码登录」tab、放大最大近正方形 canvas/img 作二维码（排除夸克下载二维码 `#react-qrcode-logo`）、scrollIntoView；**绝不 display:none 祖先/flex 居中**；②WebView 去掉 `useWideViewPort/loadWithOverviewMode`（改 `textZoom=130` 正常布局），去掉首次清 Cookie + reload（白屏+误清登录态元凶）；③加 `onPageStarted/onReceivedError` + 加载中/失败覆盖层 + 重试按钮，杜绝无提示白屏；④`rememberUpdatedState(selected)` 修 WebViewClient 闭包捕获过时站点。**教训：Android WebView 不要再移植上游那套祖先链裁剪隔离，会白屏；用非破坏式放大即可。**
- **v46（本轮）：播放器增加滑动亮度。左半屏上下滑调亮度、右半屏上下滑调音量（HUD 也按左右分置，位置与手势分区一致）。亮度实现用当前 Activity window 的 `screenBrightness`（0.05~1），只作用于本应用窗口、不写系统设置；进入播放器时读当前窗口/系统亮度作初值，离开播放器 `onDispose` 恢复 `BRIGHTNESS_OVERRIDE_NONE` 跟随系统，避免其它页面变暗。点播 PlayerPage 与直播 LivePlayerPage 均已覆盖。**
- **v45（本轮）：网盘登录页 WebView 全白根因——桌面 UA 访问 `pan.quark.cn/login` 会 302 到首页，登录卡片 `.first-screen .right` 在服务端 HTML 里是空 `<div>`（JS 异步注入），v43 的隔离脚本命中这个空容器后把其它兄弟节点全部 `display:none`，整页变白。修复：①补齐上游第三个兜底选择器 `#登录账号`（=`.first-screen` 本体，含营销/登录结构）；②隔离脚本加 `hasContent()` 校验——候选无可见尺寸(≥40px)且无文本/表单/二维码节点时跳过，不裁空容器；③加 `window.__misatv_isolated` 防多次注入叠加裁剪。注意 `scanLoginJs` 选择器/脚本要与上游 `drive_web_login_dialog.dart` 的三个选择器保持一致，不要只照搬前两个。**
- v44（上一轮）：首页顶部放大镜改为内联展开搜索框（图标变 X 关闭、placeholder「搜索「站点名」」、回车触发搜索，不再跳二级页）。
- 版本演进补充：v33–v43 累积修复见下方；**v43（本轮）**：①网盘登录页二维码不显示——根因是手机 UA 让 `pan.quark.cn/login` 返回「下载 App」页，改桌面 UA（对齐上游 `drive_web_login_dialog.dart` 的 `_desktopUserAgent`）+ 按站点选择器隔离登录卡片居中 + 首次清会话重载 + 多次延迟注入，二维码由官方页自己渲染，不再猜 img/canvas 放大；②点击播放不再先进播放器横屏再跳登录——点播播放器改为「解析出真实地址才横屏」，needLogin 时保持竖屏直接进登录页，登录页强制竖屏 + 显示系统栏，避免横竖屏来回跳；③滑动音量改为完全跟随系统媒体音量（AudioManager.STREAM_MUSIC，flags=0 不弹系统条，用自绘 HUD），硬件音量键也同步，点播/直播一致。
- 版本演进：v8–v18 逐页还原与首页/详情修复；v19 订阅一次导入 + 去白块 + 详情播放按钮；v20 直播页改用订阅 lives/live 真实频道 + 自动横屏；v21 直播 Source error 修复 + 首页加载提速；v22 加固壳进程内取流代理 + native 解包闪退自动降级；v23 返回主页停播 + 加固壳解包防重入 + 崩溃标记单次化 + 首页缓存保留；v24 加固壳 native 随机崩溃治理（强制重解压 so + 崩溃清 native 缓存 + dexopt 改用 codeCacheDir）；v25 切断 native 崩溃死循环（连续崩溃计数退避，崩一次即停自动加载）；v26 切站点主动解锁恢复 JAR（修复屏蔽期间切 csp_ 站点停在 idle 红色错误页）；v27 对齐上游做进程内去重（initializedShellLoader + 冷启动单次 autoEnsureAttempted + loader 复用），保留自动加载与 v25 退避；**v28 真因修复：实测 logcat 证实"闪退"是 ANR（主线程 getState 抢 native 解包锁阻塞 >5s 被系统杀进程），非 native SIGSEGV——getState 去掉 synchronized**；**v29 订阅加载提速：首页内存缓存（切站点/分类/页秒开）+ 直播源并行加载 + 订阅/直播小请求短超时 + 刷新按钮 force 语义**；v30 站点选择弹窗内直接导入订阅（搜索框粘贴订阅地址→弹窗内 `importSubscription` + `afterImport`，显示导入中/成功/失败状态，成功即关闭弹窗回首页，不再跳「订阅与站点」页；普通关键字仍只做站点过滤）；v31 详情页选集由 `FlowRow` 多列胶囊改为单列垂直长条列表（每个集数独占一行、浅色圆角、文字左对齐单行省略，长集名完整显示，对齐用户参考样式）；v32 详情页整页按用户参考截图复刻：①顶部栏只留返回+收藏（去复制按钮）；②简介折叠 3 行 +「展开/收起」；③播放区改单个宽绿胶囊主按钮 + 网盘登录/搜索两个小方按钮；④选集标题「选集 · 共 N 话」；⑤新增「演职员」区（导演+主演按姓名拆分，横向圆形头像卡片+角色）；⑥「相关推荐」加「视频/相关推荐」Tab。
- **⭐ v28 重大定性纠正（最重要，勿再走回头路）：连续 v22–v27 假设的"加固壳 native SIGSEGV"是错的。** 通过 adb 连真机实时抓 logcat 拿到铁证：`ActivityManager: Killing 31442:com.misatv.compose ... after error:Input dispatching timed out` + `ANR in com.misatv.compose` + `OplusAnrThrowable: at SpiderManager.getState(SpiderManager.kt:75) → Repository.spiderReady(Repository.kt:214) → AppViewModel.loadHome:218`；`/data/anr/temp_anr_*` 的时间戳（21:09/21:22/21:52/22:37/22:38）与历次"闪退"日志完全吻合。设备上 30+ 个 tombstone 全是旧 `com.misatv.rust` 版的 SIGABRT，**没有任何 com.misatv.compose 的 signal 11 tombstone**。真因：`SpiderManager.getState()` 用 `synchronized(lock)` 读状态，而 `prepare()` 用同一把 lock 包住 `Init.init` native 解包 7~16 秒；主线程 `loadHome→spiderReady→getState()` 抢锁阻塞 >5s → 系统 ANR 杀进程。**修复：getState() 直接返回 @Volatile 的 state，不加锁。** 因 state 是 Volatile、单引用读天然安全；写仍在 prepare 的锁内保持串行语义。其他 synchronized(lock) 方法（call/syncDrive/clearCache/setDisabled）的调用方都在 Dispatchers.IO，不阻塞主线程，无需改。

### 已踩过的坑（改动前务必确认，避免重复踩）
- 加固壳：订阅顶层 spider 是全局 JAR；站点 api 形如 csp_AiNewHuaJuanGuard，实际类名要补全前缀 com.github.catvod.spider.* 再 loadClass，否则 ClassNotFoundException。
- 加固壳 playerContent 可能返回 127.0.0.1 本地代理地址；v22 已按上游移植进程内代理（LocalSpiderProxy）：只改写 `127.0.0.1/localhost/.../proxy` 的端口，壳自己的 `/chunk` 分片地址保持原样，代理请求转给蜘蛛的 proxy/proxyLocal 或全局 com.github.catvod.spider.Proxy。若"首页能显示但点播失败"，先查运行日志里 `SpiderProxy` 端口与返回状态。
- 直播 Source error：live.php?id=xxx 这类无扩展名地址会 302 到真实 .m3u8，ExoPlayer 按原后缀误判为渐进式文件。解决：播放前跟随最多 3 跳 302 拿最终地址 + 对 HLS 显式指定 MIME；失败自动切同名频道另一条线路。
- Media3 1.5.1：MediaItem.Builder 没有 setRequestHeaders；要传请求头只能走 DataSource.Factory.setDefaultRequestHeaders 或重建 MediaSourceFactory。UA 用上游同款 okhttp/3.12.0。
- 首页加载：加固壳 native 解包约 16 秒、home() 约 6 秒。已做首页结果缓存（缓存秒显、后台解包、静默刷新、失败回退缓存）；导入订阅不再同步等解包。
- 网盘 Cookie：夸克/UC/百度等线路需要先在「网盘扫码登录」保存 Cookie 才能取地址；日志出现 [quark](auth) 还没有配置夸克 Cookie 属点播凭据问题，与直播无关。Cookie 写入 NewWexFnw_preferences / 裸 Cookie 文件 / Pizazz JSON，变更后重建 Guard 实例。
- 加固壳 native 解包闪退：日志只到「JAR 就绪」、没有「prepare 成功」就重启，说明 Init.init/System.load 阶段把进程打挂（SIGSEGV/SIGABRT），Java 层 catch 不到。v22 在加载前写 `filesDir/spider_shell_pending` 标记、成功后清除；冷启动发现标记就跳过自动解包、只显示缓存。v23 修正标记语义为「单次屏蔽」：读到 loading 残留→本次跳过并改写 blocked，下次冷启动自动重试并删标记，避免永久卡 idle 必须手动加载。首页重试走 `vm.retryShell()`（清屏蔽 + ensureSpider + 强制刷新）；有缓存时静默显示缓存，不再弹红色错误。注意：Repository 层不要加 Mutex/sync（依赖与 return 标签易编译失败），SpiderManager.prepare 的 `synchronized(lock)` 已串行解包。
- 加固壳 native **随机**崩溃（同一份 JAR 有时 16 秒成功、有时 8 秒崩）：崩在 `JAR 就绪` 之后的 `Init.init` native 阶段（System.load + 解密 guard），Java try/catch 抓不到，RuntimeLog 断在「JAR 就绪」。
  - v24 曾假设「半写缓存被复用」，改强制重解压 + 清缓存 + codeCacheDir；实测无效——**推翻该假设**。「JAR 就绪」0.02s/0.25s 的差异只是首次解压与缓存命中的 IO 差异，不是崩溃诱因。
  - JAR 结构：classes.dex(40KB, 混淆) + assets/wexguard_v7.so(32位ARM) + wexguard_v8.so(64位AArch64, 均标准 JNI: JNI_OnLoad/libDexNative.so) + assets/wexshinidie.guard(1MB 加密载荷)。壳经 TCCL `getResourceAsStream("assets/wexguard_v8.so")` 读字节自行 System.load，不依赖我们解压的目录。
  - Java 层已穷尽（chmod 只读、避免重复 Init、清缓存、强制解压、dexopt 目录），均无效。（早期曾误判为「设备侧 native/ABI/内存兼容问题」，后被提交历史推翻，见下方「崩溃真正根因」。）
  - **崩溃真正根因（v27 前通过提交历史还原，推翻上面所有 native 兼容猜想）**：用户反馈「v20 之前从不闪退」。拉取全量提交对比发现分水岭是 `9ef4e32`（commit message 含 `auto-restore on cold start` + `use spiderReady() for csp_ sites`）——它把加固壳从「不自动解包」改成「每次冷启动无条件 ensureSpider」。铁证：`SpiderManager.kt` 在 v19/v20/v21 三个版本 **md5 完全相同**（native 加载代码一行没改），变的只有「何时调用它」。`9ef4e32` 之前 `init{}` 根本不 ensureSpider，csp_ 站点 token 为空所以也不走 JAR → 从不 System.load → 从不崩。上游 `yagami-hue/MisaTV` 的 Android 端 `SpiderHostPlugin.kt` 走同样的 System.load+Init.init，但它有 `initializedShells`（Init.init 全局只一次）+ `loaders.getOrPut`（ClassLoader 复用），且桌面端用 unidbg 模拟根本不 System.load。**所以崩溃是「反复自动解包」这个行为引入的，不是设备 ABI 问题。** 要继续深挖仍需 logcat native backtrace（tombstone / signal 11），Java 日志看不到 native 栈。
  - v25 止血：native 崩溃高概率时「单次屏蔽后自动重试」=崩溃死循环（自动加载→崩→重启→自动加载）。改为崩溃标记带计数 `loading:N`/`blocked:N`，`AUTO_LOAD_MAX_CRASHES=1`：崩一次即停止自动加载、显示缓存、把主动权交还用户（手动「重试」/「加载 JAR」清计数）。用户手动加载不受限。
  - 崩溃有两个不同阶段：**阶段A** 解包期（`JAR 就绪` 后无 `prepare 成功` 就重启，Java 标记能捕获）；**阶段B** 就绪后 (`prepare 成功` + `home` 已返回数据，约 2 秒后重启，疑似 Guard 后台线程/解码 native 崩溃，标记已 clear 故捕获不到)。日志出现「prepare 成功 + 多次 home 都返回数据，随后重启」即阶段B，Java 层同样无解，仍需 native backtrace。
  - v26：v25 屏蔽期内用户**主动切站点**时，JAR 一直是 idle，首页抛「站点没有返回内容 · 加固壳 JAR 状态：idle」红色错误页。修复：`AppViewModel.switchSite` 检测到切到未就绪的 csp_ 站点时 `allowShellAutoLoad()` 解屏蔽 + 后台 `ensureSpider()` + 就绪后 `loadHome(force=true)`。所有切站点统一走 `HomePage → vm.switchSite()`，常规/沉浸模式均覆盖。解包串行仍由 `SpiderManager.prepare` 的 `synchronized(lock)` 保证，不会并发 System.load。
  - v27（按「自动加载 + 去重」方向，对齐上游工程细节，不碰 native 层）：① `SpiderManager.initShell` 加 `initializedShellLoader === loader` 去重——同一 ClassLoader 只跑一次 Init.init/System.load，Java 失败清标记允许重试（对齐上游 `initializedShells`）；② `releaseLoader()` 同步清去重标记；③ `prepare` 的 md5 复用短路加日志，同进程同 jar 不二次解包（对齐上游 `loaders.getOrPut`）；④ `Repository.ensureSpider` 加进程内一次性标志 `autoEnsureAttempted`，init/home/导入多入口只触发一次自动恢复，拿到 artifact 才置位（首次安装不误挡导入后加载）；⑤ `allowShellAutoLoad()` 统一重置该标志，用户主动重试/切站点/导入/手动加载不受限。**v25/v26 崩溃退避与切站点解锁全部保留。** 这是降低重复 System.load 概率的工程对齐，非 native 根治；若仍闪退需 tombstone。
  - **v28（真因，务必记住）：** 上面 v22–v27 全是误判。"闪退"=ANR，不是 native 崩溃。抓 logcat 铁证见「当前交付状态」⭐段。修复就一行：`SpiderManager.getState()` 从 `synchronized(lock){state}` 改为 `state`（@Volatile 读无需锁）。教训：当日志出现「prepare 成功 + home 返回数据后约 2 秒重启」或「JAR 就绪后 7~16 秒重启」，先查 logcat 有没有 `Input dispatching timed out` / `ANR in`——有就是主线程锁阻塞，不是 native SIGSEGV。排查命令：`adb connect <设备>:<无线调试端口>` → `adb logcat -d | grep -iE 'ANR|Input dispatching|Killing|OplusAnrThrowable'`。
- 返回主页仍有直播/点播声音：PlayerHub 是全局单例 ExoPlayer，播放页 onDispose 必须 `pause()+stop()+clearMediaItems()`（点播页需排除画中画模式），否则退回主页继续出声；playLive 在 IO 解析地址后还要查 `currentCoroutineContext().isActive`，避免页面退出后残留任务又启动播放。
- 布局：GlassPanel 渐变不能用 Offset.Infinite（会形成白色长方形）；用卡片自身高度的竖向渐变 + 淡墨绿半透明底 + 轻阴影。系统栏 padding 不要重复叠加。

### 换电脑继续的步骤
1. 回家电脑安装 WorkBuddy，登录同一账号；找不到旧任务就新建一个任务。
2. 新任务第一句话直接说："继续 MisaTV-Compose 项目，仓库 https://github.com/Yuhaitao-920/MisaTV-Compose ，先读 README 的『接续开发须知』"。
3. 我会从仓库拉代码并据此恢复上下文；用户照常发截图 + 日志 + 简短描述即可。
4. 首次需要配置 GitHub 凭据以便推送触发云端构建（不要在聊天里明文发 token）。
