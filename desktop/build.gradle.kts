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
    // v30：保留 material-icons-extended。曾尝试 slim jar 精简图标（34MB→92KB），
    // 但 Gradle 8.9（CI 所用版本）的 Kotlin 编译不把 files() jar 加入图标编译 classpath，
    // 导致 CI 图标全部 unresolved；本地 9.3.1 正常属缓存假象。为保证 CI 稳定，回退该优化。
    implementation(compose.materialIconsExtended)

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
