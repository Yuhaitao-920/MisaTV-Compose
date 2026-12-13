package com.misatv.compose.data

import java.net.URI

/**
 * 本机/局域网接收端的跨站防护（对齐上游 services/relay/relay_access.dart + relay_origin.dart）。
 *
 * 「没有 Origin」视为原生客户端放行；浏览器跨站访问敏感路由直接拒绝，媒体路由放行。
 * 常量时间比较访问令牌，避免按响应时间猜 token。
 */
object RelayAccessPolicy {
    fun isBrowserRequest(origin: String?, secFetchSite: String?, secFetchMode: String?): Boolean =
        origin?.trim().orEmpty().isNotEmpty() ||
            secFetchSite?.trim().orEmpty().isNotEmpty() ||
            secFetchMode?.trim().orEmpty().isNotEmpty()

    fun tokenMatches(expected: String, provided: String?): Boolean {
        val want = expected.trim()
        val got = provided?.trim().orEmpty()
        if (want.isEmpty() || got.length != want.length) return false
        var diff = 0
        for (i in want.indices) diff = diff or (want[i].code xor got[i].code)
        return diff == 0
    }

    fun isPrivateTarget(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (uri.scheme != "http" && uri.scheme != "https") return false
        return isPrivateHost(uri.host.orEmpty())
    }

    fun isPrivateHost(rawHost: String): Boolean {
        var host = rawHost.trim().lowercase()
        if (host.isEmpty()) return true
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length - 1)
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".home.arpa")
        ) return true
        if (host.contains(':')) return isPrivateIpv6(host)
        val ipv4 = parseIpv4(host) ?: return false
        return isPrivateIpv4(ipv4)
    }

    private fun isPrivateIpv6(host: String): Boolean {
        val addr = host.substringBefore('%')
        if (addr == "::" || addr == "::1") return true
        val lastColon = addr.lastIndexOf(':')
        if (lastColon >= 0 && addr.substring(0, lastColon).endsWith("::ffff")) {
            val mapped = parseIpv4(addr.substring(lastColon + 1))
            if (mapped != null && isPrivateIpv4(mapped)) return true
        }
        val first = addr.substringBefore(':')
        if (first.isEmpty()) return true
        if (first.startsWith("fc") || first.startsWith("fd")) return true
        return Regex("^fe[89ab]").containsMatchIn(first)
    }

    /** 兼容浏览器 IPv4 写法：127.0.0.1 / 127.1 / 2130706433。 */
    private fun parseIpv4(host: String): Long? {
        val parts = host.split('.')
        if (parts.isEmpty() || parts.size > 4) return null
        val nums = parts.map { it.toLongOrNull()?.takeIf { n -> n >= 0 && it.length <= 10 } ?: return null }
        if (nums.size == 1) return nums[0].takeIf { it <= 0xFFFFFFFFL }
        val maxLast = when (nums.size) {
            2 -> 0xFFFFFFL
            3 -> 0xFFFFL
            else -> 0xFFL
        }
        if (nums.take(nums.size - 1).any { it > 0xFF }) return null
        if (nums.last() > maxLast) return null
        return when (nums.size) {
            2 -> (nums[0] shl 24) or nums[1]
            3 -> (nums[0] shl 24) or (nums[1] shl 16) or nums[2]
            else -> (nums[0] shl 24) or (nums[1] shl 16) or (nums[2] shl 8) or nums[3]
        }
    }

    private fun isPrivateIpv4(value: Long): Boolean {
        val a = (value shr 24) and 0xFF
        val b = (value shr 16) and 0xFF
        if (a == 0L || a == 10L || a == 127L) return true
        if (a == 169L && b == 254L) return true
        if (a == 172L && b in 16..31) return true
        if (a == 192L && b == 168L) return true
        if (a == 100L && b in 64..127) return true
        if (a == 198L && (b == 18L || b == 19L)) return true
        return a >= 224
    }
}

enum class RelayOriginVerdict { ALLOW, CROSS_SITE_DENIED, CROSS_SITE_MEDIA }

object RelayOriginPolicy {
    private val mediaPaths = setOf("/play", "/img")
    const val ALLOW_METHODS = "GET,HEAD,OPTIONS"

    fun isMediaPath(path: String): Boolean = mediaPaths.contains(path) || path.startsWith("/bt/")

    fun normalizeOrigin(origin: String?): String? {
        val raw = origin?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.host.isNullOrEmpty()) return null
        val scheme = uri.scheme.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://${uri.host.lowercase()}:$port"
    }

    fun normalizeHost(host: String?): String? {
        val raw = host?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val uri = runCatching { URI("http://$raw") }.getOrNull() ?: return null
        if (uri.host.isNullOrEmpty()) return null
        val port = if (uri.port >= 0) uri.port else 80
        return "http://${uri.host.lowercase()}:$port"
    }

    fun evaluate(path: String, origin: String?, host: String?, secFetchSite: String?): RelayOriginVerdict {
        val self = normalizeOrigin(origin)
        if (self == null) {
            if (origin?.trim().orEmpty().isEmpty()) return RelayOriginVerdict.ALLOW
            return if (isMediaPath(path)) RelayOriginVerdict.CROSS_SITE_MEDIA else RelayOriginVerdict.CROSS_SITE_DENIED
        }
        val expected = normalizeHost(host)
        if (expected != null && self == expected) return RelayOriginVerdict.ALLOW
        val site = secFetchSite?.trim()?.lowercase().orEmpty()
        if (site == "cross-site") {
            return if (isMediaPath(path)) RelayOriginVerdict.CROSS_SITE_MEDIA else RelayOriginVerdict.CROSS_SITE_DENIED
        }
        return if (isMediaPath(path)) RelayOriginVerdict.CROSS_SITE_MEDIA else RelayOriginVerdict.CROSS_SITE_DENIED
    }
}
