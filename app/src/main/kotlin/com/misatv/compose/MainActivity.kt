package com.misatv.compose

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.misatv.compose.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        RuntimeLog.init(this)
        // v73 诊断：RuntimeLog 此时才就绪，输出中继实际状态（Application.onCreate 里的启动日志更早被丢弃）。
        RuntimeLog.log("PicDiag", "app start, imageRelay=" + com.misatv.compose.spider.ImageRelay.describe())
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        // 对齐上游 AdViewFilter：隐藏加固壳/猫源 JAR 注入到 content 的推广 View。
        AdViewFilter.install(this)
        setContent { AppRoot() }
    }

    override fun onResume() {
        super.onResume()
        current = this
    }

    override fun onPause() {
        if (current === this) current = null
        super.onPause()
    }

    /** v120 老板键：双击返回键快速隐藏应用（对齐上游 boss_key_service）。 */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && BossKey.handleBack(this)) return true
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        /** v137：供海绵验证页等需要 Activity 上下文的原生对话框使用。 */
        @Volatile
        var current: MainActivity? = null

        /**
         * 把当前最新日志文件经 FileProvider 拉起系统分享面板（对齐上游 MainActivity.shareLogFile）。
         * 日志先拷到 cacheDir/share 再分享，不暴露真实存储路径；返回是否成功拉起。
         */
        fun shareLogFile(context: Context): Boolean {
            val file = RuntimeLog.shareLatestLog(context) ?: return false
            return try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "MisaTV 运行日志 ${file.name}")
                    clipData = ClipData.newRawUri("log", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "发送运行日志").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}
