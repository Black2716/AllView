package com.yg.moduread.ui

/** A LazyColumn item (a slide for PPTX) and its pixel offset, never a directory block. */
data class ReaderPosition(val listIndex: Int, val scrollOffset: Int)

/** Session positions are already list coordinates: do not apply the title/block mapping twice. */
internal fun readerPositionForRestore(
    sessionPosition: ReaderPosition?,
    documentPosition: ReaderPosition?,
    lastListIndex: Int
): ReaderPosition? {
    if (lastListIndex < 0) return null
    val position = sessionPosition ?: documentPosition ?: return null
    return ReaderPosition(
        listIndex = position.listIndex.coerceIn(0, lastListIndex),
        scrollOffset = position.scrollOffset.coerceAtLeast(0)
    )
}

/** A delayed callback from a departed reader must not write into the newly active session. */
internal fun readerPositionOwnerMatches(
    readerSessionId: Long?,
    readerUri: String?,
    activeSessionId: Long?,
    activeUri: String?
): Boolean = readerSessionId != null && readerUri != null &&
    readerSessionId == activeSessionId && readerUri == activeUri
