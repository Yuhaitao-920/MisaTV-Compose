# 运行时资源目录（不随 git 分发）

本目录原本包含 223MB 运行时资源，按上游 `yagami-hue/MisaTV` 的分发模式，
**不进 git 仓库**，需单独获取后放到本目录：

- `jvm/` — JVM 蜘蛛桥：jar（shims / native / d2j / maven）+ jlink 精简 JRE 17（约 82MB + 44MB）
- `vlc/` — 内置 libVLC（约 97MB），特殊格式兜底播放

## 获取方式（编译电脑版前必做）

从 `MisaTV-Tauri-便携版-v1.zip` 解压出 `MisaTV Tauri/resources/`，
把里面的 `jvm/` 和 `vlc/` 整个目录拷到本目录，保持结构一致：

```
src-tauri/resources/
  ├── jvm/
  │    ├── shims/  native/  d2j/  maven/   (jar)
  │    └── jre/                            (java.exe)
  └── vlc/
```

没有这些资源时编译仍可通过（Tauri 只把 `resources/` 整目录打包），
但运行后蜘蛛桥与播放器兜底会失效。资源只在打包阶段读取，源码开发不受影响。

> 与上游一致：真正体积大的 `aria2c.exe`、`shell-real/*.jar`、JRE、Python、Node 等
> 运行时也不进源码仓库，改由 Release / 便携包分发。
