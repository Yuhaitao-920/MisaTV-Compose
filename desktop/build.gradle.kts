plugins {
    kotlin("jvm") version "2.1.20"
    id("org.jetbrains.compose") version "1.8.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
    kotlin("plugin.serialization") version "2.1.20"
}

group = "com.misatv.desktop"
version = "1.0.0"

repositories {
    google()
    mavenCentral()
    maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose("org.jetbrains.compose.components:components-resources:1.8.2"))

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

compose.desktop {
    application {
        mainClass = "com.misatv.desktop.MainKt"

        // 启动快：jlink 裁剪运行时 + 只打当前 OS + 剥离无关本地库。
        // AppCDS 需要 1.13+，先用稳定版把地基跑通，后续再评估升级。
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Zip)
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
            modules("java.instrument", "java.management", "java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    sourceCompatibility = "17"
    targetCompatibility = "17"
}
