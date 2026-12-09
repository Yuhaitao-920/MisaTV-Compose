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

## 说明

这是按上游页面结构与核心行为重写的 Kotlin 版本，并非对原 Flutter Dart 源码的逐行翻译；
个别设置项与深度交互仍在持续补齐。软件仅供个人学习与技术研究使用。
