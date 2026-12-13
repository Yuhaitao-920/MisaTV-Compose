package com.misatv.compose.spider

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.misatv.compose.MainActivity
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 海绵源滑块验证页（对齐上游 ui/widgets/hyms_captcha_dialog.dart 的桥接收链路）。
 *
 * Android WebView 能直接跑验证页自己的跨域请求，因此这里不移植桌面版 do_v2 原生 patched
 * jQuery；只补两件在 TV/WebView 上必需的事：验证页注释掉的 #button 保底注入、把
 * SlideVerifyJsInterface 回传的 session 连同 WebView Cookie 一起交给 HymsNative。
 */
object HymsCaptchaDialog {
    private const val PAGE_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0"

    private const val BUTTON_PATCH = """
(function () {
  try {
    var button = document.getElementById('button');
    if (!button) {
      button = document.createElement('button');
      button.id = 'button';
      button.type = 'button';
      button.style.display = 'none';
      (document.body || document.documentElement).appendChild(button);
    }
    if (!window.__misatvButtonPatched) {
      window.__misatvButtonPatched = true;
      var original = document.querySelector.bind(document);
      document.querySelector = function (selector) {
        if (selector === '#button') return document.getElementById('button') || button;
        return original(selector);
      };
    }
    window.SlideVerifyJsInterface = window.SlideVerifyJsInterface || {};
  } catch (e) {
    console.error('[MisaTV] hyms button patch failed: ' + e);
  }
})();
"""

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun solve(context: Context, url: String): Map<String, String>? = withContext(Dispatchers.Main) {
        val activity = MainActivity.current ?: (context as? Activity) ?: return@withContext null
        val deferred = CompletableDeferred<Map<String, String>?>()

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        val web = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.userAgentString = PAGE_UA
            cookieManager.setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(SlideBridge(url, deferred), "SlideVerifyJsInterface")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    view?.evaluateJavascript(BUTTON_PATCH, null)
                }
            }
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val dialog = Dialog(activity).apply {
            setTitle("海绵源需要验证")
            setContentView(web)
            setCancelable(false)
            setOnDismissListener { deferred.tryComplete(null) }
        }
        dialog.show()
        web.loadUrl(url)
        val result = try {
            deferred.await()
        } finally {
            if (dialog.isShowing) dialog.dismiss()
            runCatching { web.destroy() }
        }
        if (result != null) RuntimeLog.log("Hyms", "滑块验证完成 cookie=${result["cookie"].orEmpty().isNotBlank()}")
        result
    }

    private class SlideBridge(
        private val pageUrl: String,
        private val deferred: CompletableDeferred<Map<String, String>?>,
    ) {
        @JavascriptInterface
        fun getSlideVerifyData(raw: String) {
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
            val sig = obj.optString("sig", "").trim()
            val ncToken = obj.optString("nc_token", "").trim()
            if (sig.isEmpty() || ncToken.isEmpty()) return
            val cookies = linkedSetOf<String>()
            for (host in listOf(pageUrl, "https://u.gslock.com/", "https://u.yyxdmn.com/", "https://u.jsyysm.com/")) {
                CookieManager.getInstance().getCookie(host).orEmpty()
                    .split(';')
                    .map { it.trim() }
                    .filter { it.contains('=') }
                    .forEach { cookies.add(it) }
            }
            val session = linkedMapOf(
                "session_id" to obj.optString("session_id", "").trim(),
                "sig" to sig,
                "nc_token" to ncToken,
            )
            if (cookies.isNotEmpty()) session["cookie"] = cookies.joinToString("; ")
            deferred.tryComplete(session)
        }
    }
}
