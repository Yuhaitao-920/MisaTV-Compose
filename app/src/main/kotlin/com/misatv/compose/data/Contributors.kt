package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * v133：关于页贡献者 / 特别感谢（对齐上游 ui/widgets/special_thanks.dart）。
 * - 内置快照：GitHub 接口拿不到（离线 / 被墙）时至少能显示核心名单。
 * - 在线拉取：api.github.com/repos/yagami-hue/MisaTV/contributors，失败保留内置快照。
 * - 合并：按 login 去重取并集，接口名单在前，拥有者（yagami-hue）置顶。
 */
object Contributors {
    const val GITHUB_REPO = "yagami-hue/MisaTV"

    data class Contributor(
        val login: String,
        val avatarUrl: String,
        val profileUrl: String,
        val contributions: Int = 0,
    )

    /** 内置快照（离线兜底）。 */
    val snapshot: List<Contributor> = listOf(
        Contributor("zxb691222238", "https://avatars.githubusercontent.com/u/165345155?v=4", "https://github.com/zxb691222238"),
        Contributor("yagami-hue", "https://avatars.githubusercontent.com/u/296063919?v=4", "https://github.com/yagami-hue"),
        Contributor("tinyhan9", "https://avatars.githubusercontent.com/u/198709718?v=4", "https://github.com/tinyhan9"),
        Contributor("Wowo82", "https://avatars.githubusercontent.com/u/122849992?v=4", "https://github.com/Wowo82"),
        Contributor("cola-prince", "https://avatars.githubusercontent.com/u/41108397?v=4", "https://github.com/cola-prince"),
        Contributor("Yuhaitao-920", "https://avatars.githubusercontent.com/u/178809214?v=4", "https://github.com/Yuhaitao-920"),
    )

    /** AI 协作者（对齐上游 special_thanks 的 AI 伙伴清单）。 */
    val aiPartners: List<Pair<String, String>> = listOf(
        "DeepSeek" to "https://www.deepseek.com",
        "Claude" to "https://claude.ai",
        "ChatGPT" to "https://chatgpt.com",
        "Gemini" to "https://gemini.google.com",
        "MiniMax" to "https://www.minimaxi.com",
        "通义千问" to "https://tongyi.aliyun.com",
        "智谱 GLM" to "https://chatglm.cn",
        "Kimi" to "https://kimi.moonshot.cn",
    )

    /** 拉取在线贡献者；失败返回 null（由调用方保留内置快照）。 */
    suspend fun fetch(): List<Contributor>? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/repos/$GITHUB_REPO/contributors?per_page=100&anon=0"
            val json = Net.get(url, mapOf("Accept" to "application/vnd.github+json"))
            if (json.isBlank()) return@runCatching null
            val arr = JSONArray(json)
            val out = mutableListOf<Contributor>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val login = o.optString("login").trim()
                if (login.isEmpty()) continue
                out += Contributor(
                    login = login,
                    avatarUrl = o.optString("avatar_url").ifBlank { "https://avatars.githubusercontent.com/$login" },
                    profileUrl = o.optString("html_url").ifBlank { "https://github.com/$login" },
                    contributions = runCatching { o.optInt("contributions") }.getOrDefault(0),
                )
            }
            if (out.isEmpty()) null else out
        }.getOrNull()
    }

    /** 合并在线名单与内置快照：接口有的排前，内置补足，拥有者置顶。 */
    fun merge(fetched: List<Contributor>?): List<Contributor> {
        val out = LinkedHashMap<String, Contributor>()
        fetched?.forEach { out.putIfAbsent(it.login.lowercase(), it) }
        snapshot.forEach { out.putIfAbsent(it.login.lowercase(), it) }
        val list = out.values.toMutableList()
        val ownerIdx = list.indexOfFirst { it.login.equals("yagami-hue", true) }
        if (ownerIdx > 0) {
            val owner = list.removeAt(ownerIdx)
            list.add(0, owner)
        }
        return list
    }
}
