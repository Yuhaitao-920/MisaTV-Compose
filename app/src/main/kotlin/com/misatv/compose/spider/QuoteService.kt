package com.misatv.compose.spider

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 在线影视台词库——按上游 `services/quotes/quote_service.dart` 移植。
 *
 * 数据源：一言（Hitokoto）公开语句包 h.json（影视）+ a.json（动画），
 * 三个镜像依次回退；只保留中文台词、丢掉占位出处、去重；7 天缓存，
 * 网络失败时依次回落到「上次缓存」→「内置精选台词」。
 */
data class MovieQuote(val line: String, val title: String) {
    /** 展示格式：台词——《片名》。 */
    val display: String get() = "$line——《$title》"

    /** 点击后全源搜索的关键词：片名里的第一段中文（去掉《》与英文副标题）。 */
    val searchKeyword: String
        get() {
            val cleaned = title.replace(Regex("[《》]"), "").trim()
            for (part in cleaned.split(Regex("\\s+"))) {
                if (part.any { it in '\u4E00'..'\u9FFF' }) return part
            }
            return cleaned
        }
}

object QuoteService {
    private const val PREF_KEY = "movie_quotes_cache_json"
    private const val TTL = 7L * 24 * 60 * 60 * 1000
    private val BUNDLES = arrayOf("h.json", "a.json")
    private val BASES = arrayOf(
        "https://sentences-bundle.hitokoto.cn/sentences/",
        "https://cdn.jsdelivr.net/gh/hitokoto-osc/sentences-bundle@latest/sentences/",
        "https://raw.githubusercontent.com/hitokoto-osc/sentences-bundle/master/sentences/",
    )
    private val GENERIC_TITLES = setOf(
        "某电影", "某电视剧", "某动画", "某动漫", "某综艺", "某节目",
        "未知", "网络", "网友", "原创", "佚名", "无",
    )
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var pool: List<MovieQuote> = emptyList()

    @Volatile
    private var poolFresh = false

    /** 同步读取内存/上次缓存，供界面首帧直接使用。 */
    fun cachedPool(context: Context): List<MovieQuote> {
        if (pool.isNotEmpty()) return pool
        val cached = readCache(context)
        if (cached != null && cached.quotes.isNotEmpty()) {
            pool = cached.quotes
            poolFresh = !cached.stale()
        }
        if (pool.isEmpty()) pool = BUILT_IN
        return pool
    }

    /** 内存 → 有效缓存 → 在线拉取 → 过期缓存 → 内置兜底。任何失败都不抛错。 */
    suspend fun load(context: Context, force: Boolean = false): List<MovieQuote> =
        withContext(Dispatchers.IO) {
            val cached = readCache(context)
            if (cached != null && cached.quotes.isNotEmpty()) {
                pool = cached.quotes
                if (!force && !cached.stale()) {
                    poolFresh = true
                    return@withContext pool
                }
            }
            val online = fetchOnline()
            if (online.isNotEmpty()) {
                pool = online
                poolFresh = true
                writeCache(context, online)
                return@withContext pool
            }
            poolFresh = false
            if (pool.isEmpty()) pool = BUILT_IN
            pool
        }

    private fun fetchOnline(): List<MovieQuote> {
        val merged = LinkedHashMap<String, MovieQuote>()
        for (bundle in BUNDLES) {
            for (base in BASES) {
                val quotes = try {
                    val req = Request.Builder().url("$base$bundle").build()
                    client.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) continue
                        parseBundle(r.body?.string().orEmpty())
                    }
                } catch (_: Exception) {
                    emptyList()
                }
                if (quotes.isNotEmpty()) {
                    quotes.forEach { merged.putIfAbsent("${it.line}|${it.title}", it) }
                    break
                }
            }
        }
        return merged.values.toList()
    }

    /** 解析一言语句包（JSON 数组），过滤纯外文/占位出处/超长/重复项。 */
    private fun parseBundle(json: String): List<MovieQuote> {
        val raw = try {
            JSONArray(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val out = LinkedHashMap<String, MovieQuote>()
        for (i in 0 until raw.length()) {
            val item = raw.optJSONObject(i) ?: continue
            val line = cleanLine(item.optString("hitokoto"))
            val title = cleanTitle(item.optString("from"))
            if (line.isEmpty() || title.isEmpty()) continue
            if (!containsChinese(line)) continue
            if (line.length > 60 || title.length > 40) continue
            if (title in GENERIC_TITLES) continue
            val lower = title.lowercase()
            if (lower.contains("http") || title.contains("www.")) continue
            out.putIfAbsent("$line|$title", MovieQuote(line, title))
        }
        return out.values.toList()
    }

    private fun cleanLine(raw: String): String {
        var line = raw.replace(Regex("\\s+"), " ").trim()
        line = line.replace(Regex("^[“\"「『]+"), "")
        line = line.replace(Regex("[”\"」』]+$"), "")
        line = line.replace(Regex("[。.]+$"), "")
        return line.trim()
    }

    private fun cleanTitle(raw: String): String {
        var title = raw.replace(Regex("\\s+"), " ").trim()
        while (title.length > 2 && title.startsWith("《") && title.endsWith("》")) {
            title = title.substring(1, title.length - 1).trim()
        }
        return title
    }

    private fun containsChinese(text: String) = text.any { it in '\u4E00'..'\u9FFF' }

    private fun readCache(context: Context): Cached? {
        val raw = sp(context).getString(PREF_KEY, "").orEmpty()
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("quotes") ?: return null
            val quotes = ArrayList<MovieQuote>()
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                if (pair.length() < 2) continue
                val line = pair.optString(0).trim()
                val title = pair.optString(1).trim()
                if (line.isNotEmpty() && title.isNotEmpty()) quotes.add(MovieQuote(line, title))
            }
            if (quotes.isEmpty()) null else Cached(obj.optLong("fetchedAt", 0), quotes)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(context: Context, quotes: List<MovieQuote>) {
        try {
            val arr = JSONArray()
            quotes.forEach { q -> arr.put(JSONArray().put(q.line).put(q.title)) }
            val obj = JSONObject().put("fetchedAt", System.currentTimeMillis()).put("quotes", arr)
            sp(context).edit().putString(PREF_KEY, obj.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE)

    private data class Cached(val fetchedAt: Long, val quotes: List<MovieQuote>) {
        fun stale() = fetchedAt <= 0 || System.currentTimeMillis() - fetchedAt >= TTL
    }

    /** 内置兜底：与上游 movie_quotes.dart 一致，离线也能显示与轮换。 */
    private val BUILT_IN = listOf(
        MovieQuote("你的心脏不会呐喊吗", "海贼王"),
        MovieQuote("人的梦想是不会结束的", "海贼王"),
        MovieQuote("生活就像一盒巧克力，你永远不知道下一颗是什么味道", "阿甘正传"),
        MovieQuote("希望是美好的，也许是人间至善，而美好的事物永不消逝", "肖申克的救赎"),
        MovieQuote("有些鸟儿是关不住的，它们的每一片羽毛都闪耀着自由的光辉", "肖申克的救赎"),
        MovieQuote("要么忙着活，要么忙着死", "肖申克的救赎"),
        MovieQuote("曾经有一份真诚的爱情放在我面前，我没有珍惜", "大话西游"),
        MovieQuote("做人如果没有梦想，跟咸鱼有什么分别", "少林足球"),
        MovieQuote("我命由我不由天", "哪吒之魔童降世"),
        MovieQuote("这世上只有一种病，穷病", "我不是药神"),
        MovieQuote("我们一路奋战，不是为了改变世界，而是为了不让世界改变我们", "熔炉"),
        MovieQuote("人生就是不断地放下，但最痛心的是，没来得及好好道别", "少年派的奇幻漂流"),
        MovieQuote("世界这么大，人生这么长，总会有这么一个人，让你想要温柔地对待", "哈尔的移动城堡"),
        MovieQuote("我不知道将去何方，但我已在路上", "千与千寻"),
        MovieQuote("人生就是一列开往坟墓的列车，路途上会有很多站，很难有人可以自始至终陪着走完", "千与千寻"),
        MovieQuote("只有一个人在旅行时，才听得到自己的声音", "魔女宅急便"),
        MovieQuote("越是试着忘记，越是记得深刻", "天空之城"),
        MovieQuote("我们的孤独就像天空中漂浮的城市，仿佛是一个秘密，却无从述说", "天空之城"),
        MovieQuote("如果你不出去走走，你就会以为这就是世界", "天堂电影院"),
        MovieQuote("人生和电影不同，人生辛苦多了", "天堂电影院"),
        MovieQuote("真正的死亡是世界上再没有一个人记得你", "寻梦环游记"),
        MovieQuote("家人是比梦想更重要的事情", "寻梦环游记"),
        MovieQuote("生活总会有点不顺意，我们都会犯错，重要的是你开始改变", "疯狂动物城"),
        MovieQuote("不要让别人告诉你，你不能做什么", "当幸福来敲门"),
        MovieQuote("如果你有梦想，就要守护它", "当幸福来敲门"),
        MovieQuote("所有的大人都曾经是小孩，虽然只有少数人记得", "小王子"),
        MovieQuote("如果我没有刀，我就不能保护你；如果我有刀，我就不能拥抱你", "剪刀手爱德华"),
        MovieQuote("我们笑着说再见，却深知再见遥遥无期", "海上钢琴师"),
        MovieQuote("有些人浅薄，有些人金玉其外败絮其中，但总有一天，你会遇到一个彩虹般绚丽的人", "怦然心动"),
        MovieQuote("愿你在被打击时，记起你的珍贵，抵抗恶意", "无问西东"),
        MovieQuote("爱你所爱，行你所行，听从你心，无问西东", "无问西东"),
        MovieQuote("不抛弃，不放弃", "士兵突击"),
        MovieQuote("我等了三年，就是要等一个机会，我要争一口气", "英雄本色"),
        MovieQuote("出来混，迟早要还的", "无间道"),
        MovieQuote("对不起，我是警察", "无间道"),
        MovieQuote("活下去，像牲口一样活下去", "芙蓉镇"),
        MovieQuote("不要温和地走进那个良夜", "星际穿越"),
        MovieQuote("我要你知道，在这个世界上总有一个人是等着你的", "半生缘"),
    )
}
