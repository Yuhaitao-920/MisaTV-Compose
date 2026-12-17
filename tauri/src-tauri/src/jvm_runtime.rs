//! JVM 蜘蛛运行时：释放内置 jar 到数据目录，定位 JRE，构造 SpiderHost classpath。
//! 对齐 Kotlin 版 JvmRuntime.kt / DesktopPaths.kt。
use crate::DesktopPaths;
use once_cell::sync::OnceCell;
use std::fs;
use std::path::{Path, PathBuf};

const SHIM_JARS: &[&str] = &[
    "stubs.jar", "spider-host.jar", "shell-shim.jar", "native-bridge.jar",
    "aowu-shim.jar", "prefs-shim.jar", "okhttp4-compat.jar", "proxy-bridge.jar",
    "bigstr-repair.jar", "go-proxy-shim.jar",
];

const NATIVE_JARS: &[&str] = &[
    "unidbg-android-0.9.9.jar", "unidbg-api-0.9.9.jar",
    "unidbg-unicorn2-0.9.9.jar", "unidbg-dynarmic-0.9.9.jar",
    "unicorn-1.0.15.jar", "capstone-3.1.8.jar", "keystone-0.9.7.jar",
    "demumble-1.0.4.jar", "commons-codec-1.21.0.jar",
    "commons-collections4-4.5.0.jar", "commons-io-2.21.0.jar",
    "fastjson-1.2.83.jar", "apk-parser-2.6.10.jar", "jna-5.10.0.jar",
    "native-lib-loader-2.3.5.jar", "asm-9.7.jar",
    "slf4j-api-2.0.16.jar", "slf4j-simple-2.0.16.jar",
];

static RESOURCE_DIR: OnceCell<PathBuf> = OnceCell::new();

/// 资源根目录：dev 模式用 src-tauri/resources，打包后在 exe 同级 resources/。
pub fn resource_dir() -> PathBuf {
    RESOURCE_DIR.get_or_init(|| {
        let exe = std::env::current_exe().unwrap_or_default();
        let exe_dir = exe.parent().unwrap_or(Path::new("."));
        // 打包后 resources 与 exe 同级；dev 时 current_exe 在 target/debug，
        // 用 CARGO_MANIFEST_DIR（编译期常量）回退到源码目录。
        let bundled = exe_dir.join("resources");
        if bundled.join("jvm/shims/spider-host.jar").exists() {
            bundled
        } else {
            PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("resources")
        }
    }).clone()
}

fn copy_if_changed(src: &Path, dst: &Path) -> Result<bool, String> {
    let bytes = fs::read(src).map_err(|e| format!("读取内置资源失败 {}: {}", src.display(), e))?;
    let need = match fs::metadata(dst) {
        Ok(m) => m.len() != bytes.len() as u64,
        Err(_) => true,
    };
    if need {
        if let Some(p) = dst.parent() { fs::create_dir_all(p).map_err(|e| e.to_string())?; }
        fs::write(dst, bytes).map_err(|e| format!("释放资源失败 {}: {}", dst.display(), e))?;
    }
    Ok(need)
}

/// 释放 shims 到 data/shims/，返回该目录。
pub fn prepare_shims() -> Result<PathBuf, String> {
    let out = DesktopPaths::shims_dir();
    let res = resource_dir().join("jvm/shims");
    for name in SHIM_JARS {
        copy_if_changed(&res.join(name), &out.join(name))?;
    }
    Ok(out)
}

/// 释放 unidbg 运行期到 data/native/。
pub fn prepare_native() -> Result<PathBuf, String> {
    let out = DesktopPaths::native_dir();
    let res = resource_dir().join("jvm/native");
    for name in NATIVE_JARS {
        copy_if_changed(&res.join(name), &out.join(name))?;
    }
    // d2j 与 maven 也释放（对齐 JvmRuntime：d2j 供 ARM 解包，maven 供依赖兜底）。
    for sub in ["d2j", "maven"] {
        let r = resource_dir().join("jvm").join(sub);
        let d = DesktopPaths::data_dir().join(sub);
        if let Ok(rd) = fs::read_dir(&r) {
            for e in rd.flatten() {
                if e.path().is_file() {
                    copy_if_changed(&e.path(), &d.join(e.file_name()))?;
                }
            }
        }
    }
    Ok(out)
}

/// 查找 java.exe：① 随包 jre/ ② resources 内的精简 JRE ③ runtime/bin ④ JAVA_HOME ⑤ PATH。
pub fn find_java() -> Result<PathBuf, String> {
    let base = DesktopPaths::exe_dir();
    let res = resource_dir();
    let mut candidates: Vec<PathBuf> = vec![
        base.join("jre/bin/java.exe"),
        base.join("runtime/bin/java.exe"),
        // 打包后 JRE 随 resources 一起分发（对齐 Tauri bundle resources）。
        res.join("jvm/jre/bin/java.exe"),
        res.join("jre/bin/java.exe"),
    ];
    if let Ok(jh) = std::env::var("JAVA_HOME") {
        candidates.push(Path::new(&jh).join("bin/java.exe"));
        candidates.push(Path::new(&jh).join("bin/java"));
    }
    candidates.push(PathBuf::from("java.exe"));
    candidates.push(PathBuf::from("java"));

    let mut last = String::new();
    for c in candidates {
        if let Ok(out) = std::process::Command::new(&c).arg("-version").output() {
            if out.status.success() {
                let v = String::from_utf8_lossy(&out.stdout).to_string()
                    + &String::from_utf8_lossy(&out.stderr);
                if major_version(&v) >= 17 {
                    return Ok(c);
                }
                last = format!("版本不足 17: {}", c.display());
            } else {
                last = format!("退出码非0: {}", c.display());
            }
        } else {
            last = format!("无法执行: {}", c.display());
        }
    }
    Err(format!("未找到 Java 17+（{}）。请安装 JDK 17 或随包附带 jre/。", last))
}

fn major_version(out: &str) -> i32 {
    // 形如 openjdk version "17.0.21" 或 java version "1.8.0_xxx"
    let re = regex::Regex::new(r#"version\s+"?(\d+)(?:\.(\d+))?"#).unwrap();
    if let Some(cap) = re.captures(out) {
        let first: i32 = cap.get(1).and_then(|m| m.as_str().parse().ok()).unwrap_or(0);
        if first == 1 {
            return cap.get(2).and_then(|m| m.as_str().parse().ok()).unwrap_or(0);
        }
        return first;
    }
    0
}

/// JVM 17 兼容参数（对齐 JvmRuntime.jvmCommonArgs + OPEN_PACKAGES）。
pub fn jvm_common_args() -> Vec<String> {
    let mut args = vec![
        "-noverify".into(), "-Xms16m".into(),
        "-XX:MaxMetaspaceSize=256m".into(), "-XX:+UseSerialGC".into(),
        "-XX:TieredStopAtLevel=1".into(),
        "-Djava.security.manager=allow".into(),
        "-Dfile.encoding=UTF-8".into(),
        "-Dsun.stdout.encoding=UTF-8".into(),
        "-Dsun.stderr.encoding=UTF-8".into(),
    ];
    for pkg in [
        "java.base/java.lang", "java.base/java.lang.reflect", "java.base/java.lang.invoke",
        "java.base/java.util", "java.base/java.util.concurrent", "java.base/java.io",
        "java.base/java.net", "java.base/java.nio", "java.base/java.security",
        "java.base/java.text", "java.base/sun.net.www.protocol.jar",
    ] {
        args.push(format!("--add-opens={}=ALL-UNNAMED", pkg));
    }
    args
}

/// 原生桥参数（对齐 JvmRuntime.nativeProps）。
pub fn native_props(java_exe: &Path) -> Vec<String> {
    let cache = DesktopPaths::spider_cache_dir();
    let patch = DesktopPaths::payloads_dir();
    let native = DesktopPaths::native_dir();
    let runtime_dex = native.join("runtime_dex");
    let d2j = DesktopPaths::data_dir().join("d2j");
    let mut cp = Vec::new();
    if let Ok(rd) = fs::read_dir(&d2j) {
        for e in rd.flatten() {
            let n = e.file_name().to_string_lossy().to_string();
            if n.ends_with(".jar") { cp.push(e.path().to_string_lossy().to_string()); }
        }
    }
    cp.sort();
    let d2j_cp = cp.join(&std::path::MAIN_SEPARATOR.to_string());
    let s = |p: &Path| p.to_string_lossy().to_string();
    vec![
        "-Dtvbox.native.backend=dynarmic".into(),
        format!("-Dtvbox.native.work={}", s(&cache)),
        format!("-Dtvbox.native.patch={}", s(&patch)),
        format!("-Dtvbox.d2j.java={}", s(java_exe)),
        format!("-Dtvbox.d2j.cp={}", d2j_cp),
        format!("-Dtvbox.d2j.cache={}", s(&runtime_dex)),
        format!("-Dtvbox.spiderCacheDir={}", s(&cache)),
        "-Dmisatv.spider.playbackScanDialogs=false".into(),
        "-Djna.nosys=true".into(),
    ]
}

/// 构造 SpiderHost classpath（shims + native + d2j + maven 全部 jar）。
pub fn build_classpath() -> Result<String, String> {
    let mut jars: Vec<PathBuf> = Vec::new();
    // maven 目录含 gson/okhttp/jsoup/json 等运行期依赖，必须纳入 classpath，
    // 否则 SpiderHost 启动时 NoClassDefFoundError: com/google/gson/Gson。
    for sub in ["shims", "native", "d2j", "maven"] {
        let d = DesktopPaths::data_dir().join(sub);
        if let Ok(rd) = fs::read_dir(&d) {
            for e in rd.flatten() {
                if e.path().extension().and_then(|x| x.to_str()) == Some("jar") {
                    jars.push(e.path());
                }
            }
        }
    }
    if jars.is_empty() {
        // 若尚未释放，先释放再重试。
        prepare_shims()?;
        prepare_native()?;
        for sub in ["shims", "native", "d2j", "maven"] {
            let d = DesktopPaths::data_dir().join(sub);
            if let Ok(rd) = fs::read_dir(&d) {
                for e in rd.flatten() {
                    if e.path().extension().and_then(|x| x.to_str()) == Some("jar") {
                        jars.push(e.path());
                    }
                }
            }
        }
    }
    jars.sort();
    let sep = if cfg!(windows) { ";" } else { ":" };
    Ok(jars.iter().map(|p| p.to_string_lossy().to_string()).collect::<Vec<_>>().join(sep))
}
