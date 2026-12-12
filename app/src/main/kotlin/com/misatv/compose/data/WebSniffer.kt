package com.misatv.compose.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * v118：网页嗅探（对齐上游 web_sniffer.dart）。在 WebView 里加载目标网页，注入 JS 收集
 * video/source/性能资源/页面 HTML 里的 m3u8/mp4/flv 地址，按清晰度排名返回最佳候选。
 * 上游用 onLoadResource 实时抓网络请求；Android WebView 侧用 shouldInterceptRequest 记录
 * 媒体请求 URL（见 UI 层），加上定时 evaluateJavascript 页面扫描，双管齐下。
 */
object WebSniffer {
    @Serializable
    data class ScanResult(
        val media: List<String> = emptyList(),
        val frames: List<Frame> = emptyList(),
        val failed: Boolean = false,
    ) {
        @Serializable
        data class Frame(val src: String = "", val w: Int = 0, val h: Int = 0)
    }

    data class Hit(
        val url: String,
        val rank: Int,
        val source: String,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    /** 页面扫描脚本：返回 JSON {media, frames, failed}。对齐上游 _scanScript。 */
    val SCAN_SCRIPT: String = """
(function () {
  var media = [], frames = [], seen = {};
  function add(u, base) {
    if (!u || typeof u !== 'string') return;
    if (u.indexOf('blob:') === 0 || u.indexOf('data:') === 0) return;
    if (base && u.indexOf('http') !== 0) {
      try { u = new URL(u, base).href; } catch (e) { return; }
    }
    if (seen[u]) return;
    seen[u] = 1;
    if (media.length < 60) media.push(u);
  }
  try {
    var hooked = window.__misatvSniff || [];
    for (var h = 0; h < hooked.length && h < 50; h++) add(hooked[h], location.href);
  } catch (e) {}
  try {
    performance.getEntriesByType('resource').forEach(function (e) { add(e.name, location.href); });
  } catch (e) {}
  document.querySelectorAll('video,audio').forEach(function (v) {
    add(v.currentSrc, location.href);
    add(v.src, location.href);
    try { v.muted = true; } catch (e) {}
    try { var p = v.play(); if (p && p.catch) p.catch(function () {}); } catch (e) {}
  });
  document.querySelectorAll('source').forEach(function (s) { add(s.src, location.href); });
  document.querySelectorAll('embed,object').forEach(function (o) { add(o.src || o.getAttribute('data'), location.href); });
  document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"]').forEach(function (m) {
    add(m.getAttribute('content'), location.href);
  });
  var html = document.documentElement ? document.documentElement.innerHTML : '';
  var m = html.match(/https?:\/\/[^"'\s<>]+\.(?:m3u8|mp4|flv|m4s|ts)[^"'\s<>]*/gi) || [];
  for (var i = 0; i < m.length && i < 30; i++) add(m[i], location.href);
  document.querySelectorAll('iframe').forEach(function (f) {
    var src = f.src || f.getAttribute('data-src') || '';
    if (!src) return;
    var r = null;
    try { r = f.getBoundingClientRect(); } catch (e) {}
    frames.push({ src: src, w: r ? Math.round(r.width) : 0, h: r ? Math.round(r.height) : 0 });
    try {
      var d = f.contentDocument;
      if (d) {
        d.querySelectorAll('video,source').forEach(function (v) { add(v.currentSrc || v.src, src); });
        f.contentWindow.performance.getEntriesByType('resource').forEach(function (e) { add(e.name, src); });
      }
    } catch (e) {}
  });
  var text = document.body ? (document.body.innerText || '') : '';
  var failed = /视频加载失败|资源未同步|播放失败|无法播放|not found/i.test(text);
  return JSON.stringify({ media: media, frames: frames, failed: failed });
})()
    """.trimIndent()

    /** 请求钩子：在页面脚本执行前注入，记录媒体 XHR/fetch/视频请求到 window.__misatvSniff。 */
    val HOOK_SCRIPT: String = """
(function () {
  window.__misatvSniff = window.__misatvSniff || [];
  var push = function (u) {
    if (!u) return;
    if (window.__misatvSniff.indexOf(u) < 0 && window.__misatvSniff.length < 80) window.__misatvSniff.push(u);
  };
  var OldXHR = window.XMLHttpRequest;
  if (OldXHR) {
    var open = OldXHR.prototype.open;
    OldXHR.prototype.open = function (method, url) { push(url); return open.apply(this, arguments); };
  }
  try {
    var of = window.fetch;
    if (of) window.fetch = function (input) { push(typeof input === 'string' ? input : (input && input.url)); return of.apply(this, arguments); };
  } catch (e) {}
})();
    """.trimIndent()

    fun parseResult(raw: String): ScanResult = runCatching {
        json.decodeFromString<ScanResult>(raw)
    }.getOrDefault(ScanResult())

    /** 地址排名：m3u8=3 > mp4/flv=2 > ts/m4s=1 > 其它=0（对齐上游 _rank）。 */
    fun rank(url: String): Int {
        val lower = url.lowercase(java.util.Locale.getDefault())
        return when {
            lower.contains(".m3u8") -> 3
            lower.contains(".mp4") || lower.contains(".flv") -> 2
            lower.contains(".ts") || lower.contains(".m4s") -> 1
            else -> 0
        }
    }

    /** 广告/占位资源不是候选（对齐上游 _isJunkUrl）。 */
    fun isJunk(url: String): Boolean {
        val lower = url.lowercase(java.util.Locale.getDefault())
        val junk = listOf(
            "adposter", "advert", "adserver", "/ads/", "ad_", "banner", "poster",
            "placeholder", "loading", "logo", "sprite", "thumb", "hm.js",
            "google-analytics", "googletagmanager", "doubleclick", "favicon",
        )
        return junk.any { lower.contains(it) }
    }

    /** 从候选集合里挑最佳（m3u8 优先）；也可被 UI 用来汇总网络请求 + 页面扫描的结果。 */
    fun best(candidates: Collection<String>): Hit? {
        var bestUrl = ""
        var bestRank = 0
        for (raw in candidates) {
            val url = raw.trim()
            if (url.isEmpty() || url.startsWith("blob:", true) || url.startsWith("data:", true)) continue
            if (isJunk(url)) continue
            val r = rank(url)
            if (r <= 0 || r <= bestRank) continue
            bestUrl = url; bestRank = r
        }
        return if (bestUrl.isBlank()) null else Hit(bestUrl, bestRank, "嗅探")
    }
}
