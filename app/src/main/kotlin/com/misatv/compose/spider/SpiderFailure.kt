package com.misatv.compose.spider

/**
 * 蜘蛛失败结构化归因（逐函数对齐上游 services/jar_spider/spider_failure.dart）。
 *
 * 此前播放失败只把原始异常串塞给用户（socketexception / 404 / 缺少 JVM…），
 * 用户看不懂也无法判断该做什么。这里把原始错误归到 7 类，给出一句话结论 +
 * 下一步提示 + 是否用户可自行解决，同时保留原始摘要供排查。
 */
enum class SpiderFailureKind {
    RUNTIME_MISSING,   // 缺少 JVM / Python / 加固壳运行时
    RUNTIME_INSTALLING,// 运行时正在准备
    SOURCE_BROKEN,     // 蜘蛛脚本失效（404/内容过小/语法错）
    ACCESS_DENIED,     // HTTP 403 明确拒绝
    NETWORK,           // 网络或代理问题
    NEEDS_EXT,         // 需要补 ext 配置
    UNKNOWN,           // 无法归因
}

data class SpiderFailure(
    val kind: SpiderFailureKind,
    val title: String,
    val hint: String,
    val detail: String,
    val actionable: Boolean = false,
) {
    val message: String get() = "$title（$hint）"
    override fun toString(): String = "$title：$hint"
}

object SpiderFailures {
    private val TITLES = mapOf(
        SpiderFailureKind.RUNTIME_MISSING to "缺少运行时",
        SpiderFailureKind.RUNTIME_INSTALLING to "正在准备运行时",
        SpiderFailureKind.SOURCE_BROKEN to "源脚本失效",
        SpiderFailureKind.ACCESS_DENIED to "源服务拒绝访问（HTTP 403）",
        SpiderFailureKind.NETWORK to "网络或代理异常",
        SpiderFailureKind.NEEDS_EXT to "需要补充 ext 配置",
        SpiderFailureKind.UNKNOWN to "源调用失败",
    )
    private val HINTS = mapOf(
        SpiderFailureKind.RUNTIME_MISSING to "随包运行时不可用，请重新安装应用后重试",
        SpiderFailureKind.RUNTIME_INSTALLING to "正在准备随包运行时，稍后重试即可",
        SpiderFailureKind.SOURCE_BROKEN to "建议换用其他源，或联系订阅提供者更新",
        SpiderFailureKind.ACCESS_DENIED to "检查代理出口、更新订阅或源；仍失败请联系订阅提供者",
        SpiderFailureKind.NETWORK to "检查网络与代理设置后重试",
        SpiderFailureKind.NEEDS_EXT to "在站点编辑里补上 ext 参数",
        SpiderFailureKind.UNKNOWN to "可到「导入诊断」里对该源单独体检",
    )
    private val ACTIONABLE = mapOf(
        SpiderFailureKind.RUNTIME_MISSING to true,
        SpiderFailureKind.RUNTIME_INSTALLING to false,
        SpiderFailureKind.SOURCE_BROKEN to true,
        SpiderFailureKind.ACCESS_DENIED to true,
        SpiderFailureKind.NETWORK to true,
        SpiderFailureKind.NEEDS_EXT to true,
        SpiderFailureKind.UNKNOWN to false,
    )

    private fun condense(error: Any?): String {
        val raw = when (error) {
            is Throwable -> error.message ?: error.toString()
            else -> error?.toString() ?: ""
        }
        val oneLine = raw.replace(Regex("[\\r\\n]+"), " ").trim()
        return if (oneLine.length > 400) oneLine.substring(0, 400) else oneLine
    }

    private fun matches(haystack: String, needles: Collection<String>) = needles.any { haystack.contains(it) }

    private fun isHttp403(lower: String): Boolean =
        lower.contains("http 403") || lower.contains("403 forbidden") ||
            lower.contains("statuscode: 403") || lower.contains("code 403") ||
            Regex("\\b403\\b").containsMatchIn(lower)

    /** 把一段原始错误归因；[runtimeInstalled] 用于区分「真的没装」与「装了但起不来」。 */
    fun classify(error: Any?, runtimeInstalled: Boolean? = null): SpiderFailure {
        val detail = condense(error)
        val lower = detail.lowercase()

        val kind = when {
            matches(lower, listOf(
                "缺少 jvm 运行时", "jvm 运行时缺少", "dex2jar 工具缺失", "加固壳支持不完整",
                "缺少 python", "python 运行时", "请先在设置里下载", "请重新安装 jvm",
            )) -> SpiderFailureKind.RUNTIME_MISSING
            matches(lower, listOf("正在安装", "正在下载", "安装中", "downloading")) -> SpiderFailureKind.RUNTIME_INSTALLING
            matches(lower, listOf("需要 ext", "ext 为空", "缺少 ext")) -> SpiderFailureKind.NEEDS_EXT
            isHttp403(lower) -> SpiderFailureKind.ACCESS_DENIED
            matches(lower, listOf(
                "socketexception", "connection refused", "connection reset", "connection closed",
                "failed host lookup", "handshake", "certificate", "tls", "超时", "timed out",
                "timeout", "网络请求失败", "代理", "proxy",
            )) -> SpiderFailureKind.NETWORK
            matches(lower, listOf(
                "http 404", "http 500", "http 502", "http 503", "内容过小", "源可能已失效",
                "脚本为空", "脚本解析失败", "语法错误", "syntaxerror", "referenceerror",
                "typeerror", "蜘蛛返回错误", "jvm 启动失败", "常驻蜘蛛进程启动失败", "clickhouse",
            )) -> SpiderFailureKind.SOURCE_BROKEN
            else -> SpiderFailureKind.UNKNOWN
        }

        var title = TITLES[kind]!!
        var hint = HINTS[kind]!!
        if (kind == SpiderFailureKind.RUNTIME_MISSING && runtimeInstalled == true) {
            hint = "运行时疑似损坏，请重新安装应用恢复随包组件"
        }
        if (kind == SpiderFailureKind.ACCESS_DENIED &&
            matches(lower, listOf("签名服务", "sign service", "signature service"))
        ) {
            title = "源签名服务拒绝请求"
            hint = "签名或访问校验未通过；可检查代理出口、更新订阅或源，仍失败请联系提供者"
        }
        return SpiderFailure(kind, title, hint, detail, ACTIONABLE[kind]!!)
    }
}
