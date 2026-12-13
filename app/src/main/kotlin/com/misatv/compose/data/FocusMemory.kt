package com.misatv.compose.data

/** 焦点记忆与网格导航（对齐上游 ui/immersive/focus_memory.dart）。 */
class FocusMemory {
    private val validKeys = linkedSetOf<String>()

    @Volatile
    var lastFocused: String? = null
        private set

    val length: Int get() = validKeys.size

    fun has(key: String): Boolean = validKeys.contains(key)

    fun isFocused(key: String): Boolean = lastFocused == key

    /** 同步当前列表 key；返回被移除的 key，焦点失效时回退到 fallback。 */
    fun syncKeys(keys: Iterable<String>, fallback: String? = null): List<String> {
        val next = keys.toSet()
        val removed = validKeys - next
        validKeys.clear()
        validKeys.addAll(next)
        val previous = lastFocused
        if (previous != null && !validKeys.contains(previous)) {
            lastFocused = if (fallback != null && validKeys.contains(fallback)) fallback else null
            onChanged?.invoke(lastFocused)
        }
        return removed.toList()
    }

    var onChanged: ((String?) -> Unit)? = null

    /** 记录一次聚焦；脏 key 不污染记忆。 */
    fun remember(key: String) {
        if (key.isEmpty() || !validKeys.contains(key) || lastFocused == key) return
        lastFocused = key
        onChanged?.invoke(key)
    }

    /** 恢复目标：优先上次聚焦，其次 fallback；都不存在时返回 null（不抢焦点）。 */
    fun restoreTarget(fallback: String? = null): String? {
        val last = lastFocused
        if (last != null && validKeys.contains(last)) return last
        if (fallback != null && validKeys.contains(fallback)) return fallback
        return null
    }

    fun clear() {
        val had = lastFocused != null
        validKeys.clear()
        lastFocused = null
        if (had) onChanged?.invoke(null)
    }
}

enum class FocusDirection { LEFT, RIGHT, UP, DOWN }

/** 横向滚动 + 多行分架布局里的方向键目标计算（纯逻辑，行为可预测）。 */
class GridNavigator(private val count: Int, private val columns: Int) {
    val isEmpty: Boolean get() = count <= 0

    fun move(current: Int, direction: FocusDirection): Int? {
        if (isEmpty) return null
        val index = if (current < 0 || current >= count) 0 else current
        val cols = if (columns <= 0) 1 else columns
        return when (direction) {
            FocusDirection.LEFT -> if (index % cols == 0) null else index - 1
            FocusDirection.RIGHT -> if (index % cols == cols - 1 || index + 1 >= count) null else index + 1
            FocusDirection.UP -> if (index - cols < 0) null else index - cols
            FocusDirection.DOWN -> {
                val next = index + cols
                if (next >= count) if (index == count - 1) null else count - 1 else next
            }
        }
    }
}
