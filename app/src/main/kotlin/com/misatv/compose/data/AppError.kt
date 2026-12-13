package com.misatv.compose.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * 面向用户的统一错误分类（逐函数移植上游 core/errors/app_error.dart）。
 *
 * 各服务层原本把 SocketException / TimeoutException / HandshakeException 的英文原文
 * 直接透到界面，用户只看到一串技术细节、不知道下一步做什么。这里按异常文本归纳成
 * 少数几类，统一给出「结论 + 下一步」。只做文本判定，不改变调用链；判不出来时
 * 退回 [AppErrorKind.UNKNOWN]。
 */
enum class AppErrorKind {
    NETWORK, TIMEOUT, TLS, AUTH, NOT_FOUND, RATE_LIMITED, SERVER, HTTP_STATUS, FORMAT, CANCELLED, UNKNOWN,
}

/** 一条用户可读的错误信息。 */
data class AppErrorInfo(
    val kind: AppErrorKind,
    val title: String,
    val hint: String,
    val retryable: Boolean = true,
) {
    /** 给界面用的一行文案。 */
    val message: String get() = if (hint.isEmpty()) title else "$title（$hint）"
}

object AppError {
    /** 没有可判定信息时的兜底文案。 */
    private val UNKNOWN = AppErrorInfo(
        AppErrorKind.UNKNOWN, "请求失败", "可到设置 → 运行日志查看详情", retryable = false,
    )

    /**
     * 把任意异常归到一个用户能理解的类别。
     * [statusCode] 已知时优先按状态码判断；否则读取异常文本里的关键字。
     */
    fun describe(error: Throwable?, statusCode: Int? = null): AppErrorInfo {
        if (statusCode != null) return fromStatus(statusCode)
        val text = error?.toString().orEmpty()
        val lower = text.lowercase()
        // 异常文本里可能直接带 http 状态码（如 Net 层抛的 "HTTP 403"）。
        Regex("""http\s*(\d{3})""").find(lower)?.let { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null) return fromStatus(code)
        }
        if (text.isEmpty()) return UNKNOWN.copy(retryable = false)
        if (error is SocketTimeoutException || error is TimeoutException ||
            lower.contains("timeout") || lower.contains("timed out") || text.contains("超时")
        ) {
            return AppErrorInfo(AppErrorKind.TIMEOUT, "请求超时", "检查网络或代理后重试")
        }
        if (lower.contains("handshake") || lower.contains("certificate") ||
            lower.contains("tls") || text.contains("证书")
        ) {
            return AppErrorInfo(AppErrorKind.TLS, "证书校验失败", "检查系统时间、代理证书或更换网络")
        }
        if (lower.contains("socketexception") || lower.contains("connection refused") ||
            lower.contains("connection reset") || lower.contains("connection closed") ||
            lower.contains("failed host lookup") || lower.contains("network is unreachable") ||
            lower.contains("connection timed out") || lower.contains("connect failed") ||
            text.contains("网络请求失败") || text.contains("网络连接失败") ||
            error is IOException
        ) {
            return AppErrorInfo(AppErrorKind.NETWORK, "网络请求失败", "检查网络与代理设置后重试")
        }
        if (lower.contains("formatexception") || lower.contains("unexpected character") ||
            lower.contains("json") || text.contains("格式")
        ) {
            return AppErrorInfo(AppErrorKind.FORMAT, "返回内容格式不正确", "可能是源站变更或网络劫持，换源或稍后重试")
        }
        if (lower.contains("cancel") || text.contains("取消")) {
            return AppErrorInfo(AppErrorKind.CANCELLED, "已取消", "", retryable = false)
        }
        return UNKNOWN
    }

    private fun fromStatus(code: Int): AppErrorInfo = when {
        code == 401 || code == 403 -> AppErrorInfo(
            AppErrorKind.AUTH, "需要登录或权限不足", "更新网盘 / 站点凭据后重试",
        )
        code == 404 -> AppErrorInfo(
            AppErrorKind.NOT_FOUND, "资源不存在（HTTP 404）", "源站可能已删除该内容，换源试试",
        )
        code == 429 -> AppErrorInfo(
            AppErrorKind.RATE_LIMITED, "请求过于频繁（HTTP 429）", "稍等一会儿再试",
        )
        code >= 500 -> AppErrorInfo(
            AppErrorKind.SERVER, "站点服务异常（HTTP $code）", "稍后重试或换源",
        )
        else -> AppErrorInfo(
            AppErrorKind.HTTP_STATUS, "请求失败（HTTP $code）", "稍后重试或换源",
        )
    }

    /**
     * HTTP 状态码的用户文案（对齐上游 app_http.dart 的 _describeStatus）。
     * 401/403 针对 WebDAV / 坚果云订阅给出「地址里带账号密码」的具体指引。
     */
    fun describeStatus(status: Int, url: String = ""): String {
        if (status == 401) {
            val hasUserInfo = runCatching {
                val raw = url.substringAfter("://", "").substringBefore("/")
                raw.contains("@")
            }.getOrDefault(false)
            return if (!hasUserInfo) {
                "站点返回 HTTP 401（需要登录）。如果这是 WebDAV / 坚果云订阅，地址里要带上账号密码：https://用户名:密码@主机/路径"
            } else {
                "站点返回 HTTP 401（账号或密码不对）。请检查地址里内嵌的 WebDAV 账号密码"
            }
        }
        if (status == 403 && url.contains("@")) {
            return "站点返回 HTTP 403（凭据被拒绝）。请确认该 WebDAV 账号有权限读取此路径"
        }
        return "站点返回 HTTP $status"
    }
}
