package com.yg.moduread.data

import com.yg.moduread.format.DocFormat

/** 一次加载中发生的可观测解析降级；code 稳定，message 是人话。 */
data class DocParseWarning(
    val code: String,
    val message: String,
    val format: DocFormat? = null,
    val cause: String? = null,
    val level: Level = Level.WARNING
) {
    enum class Level { INFO, WARNING }
}

/** LoadedDoc → ReaderChrome 的轻量告警桥，只保留最近 48 份文档。 */
object DocParseWarnings {
    private const val MAX_URIS = 48
    private val store = LinkedHashMap<String, List<DocParseWarning>>()

    @Synchronized
    fun record(docUri: String?, warnings: List<DocParseWarning>) {
        if (docUri.isNullOrBlank()) return
        if (warnings.isEmpty()) store.remove(docUri) else store[docUri] = warnings.toList()
        while (store.size > MAX_URIS) store.remove(store.keys.first())
    }

    @Synchronized
    fun of(docUri: String?): List<DocParseWarning> =
        if (docUri.isNullOrBlank()) emptyList() else store[docUri] ?: emptyList()

    @Synchronized
    fun clear() = store.clear()
}
