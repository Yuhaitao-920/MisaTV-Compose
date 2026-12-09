package com.misatv.compose.spider

import android.content.Context
import dalvik.system.DexFile
import java.io.File
import java.lang.reflect.Modifier

/**
 * Bridges CatVod / TVBox spider jars to our local [Spider] contract.
 *
 * Those jars implement `com.github.catvod.spider.Spider` (or the newer
 * `com.github.catvod.crawler.Spider`) which is a different interface from
 * ours, so `isAssignableFrom` can never match. Everything is therefore
 * resolved reflectively; no remote code is imported into our classloader.
 */
internal object CatVodSpiderLoader {

    fun load(
        loader: ClassLoader,
        artifact: SpiderArtifact,
        file: File,
        context: Context,
    ): Spider? {
        val names = LinkedHashSet<String>()

        // Explicit guesses first: the site key is often the class suffix.
        artifact.name?.let { raw ->
            val simple = raw.substringAfterLast('.')
            if (raw.contains('.')) names.add(raw)
            listOf(simple, simple.replaceFirstChar { it.uppercaseChar() }).forEach { s ->
                names.add("com.github.catvod.spider.$s")
                names.add("com.github.catvod.crawler.$s")
            }
        }
        names.add("com.misatv.compose.spider.SpiderImpl")

        // Enumerate the dex so we do not have to guess the class name.
        runCatching {
            @Suppress("DEPRECATION")
            val dex = DexFile(file.absolutePath)
            val entries = dex.entries()
            while (entries.hasMoreElements()) names.add(entries.nextElement())
        }

        // Fallback that does not depend on DexFile(String) being available:
        // class descriptors live in the dex string table as plain ASCII.
        runCatching {
            java.util.zip.ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name == "classes.dex" || entry.name.endsWith("/classes.dex")) {
                        zip.getInputStream(entry).use { input ->
                            names.addAll(classNamesFromDex(input.readBytes()))
                        }
                    }
                }
            }
        }

        val ordered = names.filter { isCatVodPackage(it) } + names.toList()
        for (name in ordered.distinct()) {
            if (name.endsWith('.') || name.contains('$')) continue
            val clazz = runCatching { loader.loadClass(name) }.getOrNull() ?: continue
            if (clazz.isInterface || Modifier.isAbstract(clazz.modifiers)) continue
            if (!looksLikeSpider(clazz)) continue
            val target = runCatching { clazz.getDeclaredConstructor().newInstance() }.getOrNull()
                ?: continue
            return CatVodSpiderAdapter(target, context)
        }
        return null
    }

    private fun classNamesFromDex(bytes: ByteArray): Set<String> {
        val text = String(bytes, Charsets.US_ASCII)
        val pattern = Regex("Lcom/github/catvod/(?:spider|crawler)/[A-Za-z0-9_]+;")
        return pattern.findAll(text).map { match ->
            match.value.substring(1, match.value.length - 1).replace('/', '.')
        }.toSet()
    }

    private fun isCatVodPackage(name: String): Boolean =
        name.startsWith("com.github.catvod.spider.") ||
            name.startsWith("com.github.catvod.crawler.")

    private fun looksLikeSpider(clazz: Class<*>): Boolean {
        if (clazz.interfaces.any { isSpiderInterface(it) }) return true
        var parent = clazz.superclass
        while (parent != null) {
            if (parent.interfaces.any { isSpiderInterface(it) }) return true
            parent = parent.superclass
        }
        val methods = clazz.methods.map { it.name }.toSet()
        return ("homeContent" in methods && "detailContent" in methods && "playerContent" in methods) ||
            ("home" in methods && "detail" in methods && "play" in methods)
    }

    private fun isSpiderInterface(clazz: Class<*>): Boolean =
        clazz.name == "com.github.catvod.spider.Spider" ||
            clazz.name == "com.github.catvod.crawler.Spider"
}

/** Reflective CatVod spider: methods map 1:1 to the local [Spider] methods. */
internal class CatVodSpiderAdapter(
    private val target: Any,
    private val appContext: Context,
) : Spider {

    override fun home(params: Map<String, String>): String {
        initialize(params)
        return invokeString("homeContent", false)
            ?: invokeString("homeVideoContent")
            ?: throw SpiderLoadException("jar 未提供 homeContent/homeVideoContent")
    }

    override fun category(params: Map<String, String>): String {
        initialize(params)
        val raw = params["filter"].orEmpty()
        val tid = params["tid"] ?: raw.takeIf { it.isNotEmpty() && !it.contains('=') } ?: "1"
        val page = params["page"] ?: "1"
        val extend = HashMap<String, String>()
        if (raw.contains('=')) {
            raw.split('&').forEach { part ->
                val pair = part.split('=', limit = 2)
                if (pair.size == 2) extend[pair[0]] = pair[1]
            }
        }
        return invokeString("categoryContent", tid, page, false, extend)
            ?: throw SpiderLoadException("jar 未提供 categoryContent")
    }

    override fun search(params: Map<String, String>): String {
        initialize(params)
        val keyword = params["keyword"].orEmpty()
        val quick = params["quickSearch"]?.toBoolean() ?: false
        val page = params["page"] ?: "1"
        return invokeString("searchContent", keyword, quick, page)
            ?: invokeString("searchContent", keyword, quick)
            ?: throw SpiderLoadException("jar 未提供 searchContent")
    }

    override fun detail(params: Map<String, String>): String {
        initialize(params)
        val id = params["id"].orEmpty()
        return invokeString("detailContent", listOf(id))
            ?: invokeString("detailContent", id)
            ?: throw SpiderLoadException("jar 未提供 detailContent")
    }

    override fun play(params: Map<String, String>): String {
        initialize(params)
        val flag = params["flag"].orEmpty()
        val id = params["id"].orEmpty()
        return invokeString("playerContent", flag, id, emptyList<String>())
            ?: invokeString("playerContent", flag, id)
            ?: throw SpiderLoadException("jar 未提供 playerContent")
    }

    /** CatVod spiders receive the site's `ext` once through init(). */
    private fun initialize(params: Map<String, String>) {
        val ext = params["ext"].orEmpty()
        if (hasMethod("init", Context::class.java, String::class.java)) {
            invoke("init", appContext, ext)
        } else if (hasMethod("init", Context::class.java)) {
            invoke("init", appContext)
        }
    }

    private fun invokeString(name: String, vararg args: Any): String? {
        val result = invoke(name, *args) ?: return null
        return result as? String ?: result.toString()
    }

    private fun hasMethod(name: String, vararg types: Class<*>): Boolean =
        target.javaClass.methods.any { method ->
            method.name == name &&
                method.parameterCount == types.size &&
                method.parameterTypes.zip(types.toList()).all { (p, t) -> compatible(p, t) }
        }

    private fun invoke(name: String, vararg args: Any): Any? {
        val method = target.javaClass.methods.firstOrNull { candidate ->
            candidate.name == name &&
                candidate.parameterCount == args.size &&
                candidate.parameterTypes.zip(args.map { it.javaClass }).all { (p, a) -> compatible(p, a) }
        } ?: return null
        return runCatching {
            method.isAccessible = true
            method.invoke(target, *args)
        }.getOrElse { error ->
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            throw SpiderLoadException("调用 $name 失败: ${cause.message ?: cause.javaClass.simpleName}", cause)
        }
    }

    /** Treat boxed and primitive types as the same for reflective dispatch. */
    private fun compatible(expected: Class<*>, actual: Class<*>): Boolean {
        if (expected == Any::class.java) return true
        return box(expected).isAssignableFrom(box(actual)) || box(actual).isAssignableFrom(box(expected))
    }

    private fun box(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> Boolean::class.javaObjectType
        java.lang.Byte.TYPE -> Byte::class.javaObjectType
        java.lang.Short.TYPE -> Short::class.javaObjectType
        java.lang.Integer.TYPE -> Int::class.javaObjectType
        java.lang.Long.TYPE -> Long::class.javaObjectType
        java.lang.Float.TYPE -> Float::class.javaObjectType
        java.lang.Double.TYPE -> Double::class.javaObjectType
        java.lang.Character.TYPE -> Char::class.javaObjectType
        else -> type
    }
}
