import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.20"
    id("org.jetbrains.compose") version "1.8.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
    kotlin("plugin.serialization") version "2.1.20"
}

group = "com.misatv.desktop"
version = "1.0.0"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // v30 瘦身：不再打全量 material-icons-extended（34MB / 5000+ 图标）。
    // core（含 Icons 定义 + 13 个基础图标，858KB）+ 项目实际用到的 27 个图标 class（92KB）。
    implementation("org.jetbrains.compose.material:material-icons-core-desktop:1.7.3")
    implementation(files("libs/material-icons-slim.jar"))

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 网盘扫码登录二维码渲染（纯 Java，无本地库）。
    implementation("com.google.zxing:core:3.5.3")
    // v29 内置播放器：VLCJ CallbackVideoSurface 把帧回调到 Compose Canvas（对齐上游 fvp/libmdk）。
    // native libVLC 由 CI stage 到 exe 同级 vlc/，不把 77MB DLL 塞进主 jar。
    implementation("uk.co.caprica:vlcj:4.12.1")
}

compose.desktop {
    application {
        mainClass = "com.misatv.desktop.MainKt"

        // 启动快：jlink 裁剪运行时 + 只打当前 OS + 剥离无关本地库。
        // AppCDS 需要 1.13+，先用稳定版把地基跑通，后续再评估升级。
        nativeDistributions {
            targetFormats(TargetFormat.AppImage, TargetFormat.Exe, TargetFormat.Msi)
            packageName = "MisaTV Desktop"
            packageVersion = "1.0.0"
            vendor = "MisaTV Compose"
            description = "MisaTV Windows desktop client"

            windows {
                menu = true
                shortcut = true
                dirChooser = true
                upgradeUuid = "8F3C1D9A-6B7E-4C2A-9E11-5D0A7B3F2C44"
            }

            // 只保留必要的 JVM 模块，减小体积、加快启动。
            modules("java.desktop", "java.instrument", "java.management", "java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    sourceCompatibility = "17"
    targetCompatibility = "17"
}
