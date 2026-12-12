package com.misatv.compose.subtitle

import com.misatv.compose.data.Prefs
import org.json.JSONObject

/**
 * 上次选过的在线字幕记忆（对齐上游 local_store.loadSubtitleChoices / app_state.saveSubtitleChoice）。
 * key = `资源|集`，value = {p: providerId, i: id, n: 包内文件名}。
 * 只记「选了哪一条」，正文仍在字幕包缓存 `subtitles/cache/<key>.json`，重复播放读盘+挂载零网络。
 */
data class RememberedSubtitle(
    val providerId: String,
    val id: String,
    val name: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("p", providerId)
        put("i", id)
        put("n", name)
    }

    companion object {
        fun fromJson(o: JSONObject) = RememberedSubtitle(
            providerId = o.optString("p", ""),
            id = o.optString("i", ""),
            name = o.optString("n", ""),
        )
    }
}

object SubtitleChoiceMemory {
    private const val MAX_ENTRIES = 200

    fun key(resource: String, episode: String) = "$resource|$episode"

    fun load(prefs: Prefs): LinkedHashMap<String, RememberedSubtitle> {
        val out = linkedMapOf<String, RememberedSubtitle>()
        runCatching {
            val root = JSONObject(prefs.subtitleChoicesJson.ifBlank { "{}" })
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = root.opt(k) as? JSONObject ?: continue
                out[k] = RememberedSubtitle.fromJson(v)
            }
        }
        return out
    }

    fun get(prefs: Prefs, resource: String, episode: String): RememberedSubtitle? =
        load(prefs)[key(resource, episode)]

    /**
     * 记住本集用的字幕。LRU：最近用的移到末尾，超过 MAX_ENTRIES 淘汰最早的。
     */
    fun remember(prefs: Prefs, resource: String, episode: String, choice: RememberedSubtitle) {
        val all = load(prefs)
        val k = key(resource, episode)
        all.remove(k)
        all[k] = choice
        while (all.size > MAX_ENTRIES) {
            val oldest = all.keys.firstOrNull() ?: break
            all.remove(oldest)
        }
        save(prefs, all)
    }

    /** 用户点「关闭字幕」时清掉本集记忆。 */
    fun forget(prefs: Prefs, resource: String, episode: String) {
        val all = load(prefs)
        all.remove(key(resource, episode))
        save(prefs, all)
    }

    private fun save(prefs: Prefs, all: Map<String, RememberedSubtitle>) {
        val root = JSONObject()
        all.forEach { (k, v) -> runCatching { root.put(k, v.toJson()) } }
        prefs.subtitleChoicesJson = root.toString()
    }
}
