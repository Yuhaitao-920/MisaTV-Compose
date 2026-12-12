# Keep CatVod/TVBox spider bridge classes and dynamically loaded jars.
-keep class com.github.catvod.** { *; }
-keep class com.misatv.compose.spider.** { *; }
-dontwarn dalvik.system.DexFile

# ZXing core 只被动态加载的嗷呜壳 dex 引用，R8 静态看不到引用会裁掉/告警。
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
