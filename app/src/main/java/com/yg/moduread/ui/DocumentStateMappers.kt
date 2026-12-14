package com.yg.moduread.ui

import com.yg.moduread.data.LoadedDoc
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdToc
import com.yg.moduread.md.SearchIndex
import com.yg.moduread.md.TocEntry

/**
 * 加载结果 → 界面状态的映射。
 *
 * 从 ReaderViewModel.openInNewSession 里抽出来的理由：那段 25 行的
 * `DocumentState(...)` 构造夹在「取授权、读文件、写偏好、刷书签」之间，
 * 导致一次打开流程有 90 行。构造本身是纯函数（输入 LoadedDoc + 上次位置，
 * 输出 DocumentState），抽出来后可单独断言「目录来源、锚点表、索引是否一致」。
 *
 * 关键规则（全部保留原样）：
 *  - PDF 的 outline 优先于正文 Heading 生成的目录 —— 它带真实层级；
 *  - PDF 目录的 blockIndex 用真实页码，因为第 page 页就是第 page 个 PdfPage 块；
 *  - anchors 由最终 toc 生成，保证「点目录项」与「点正文锚点」落到同一块。
 *  - PPTX 的目录/搜索索引仍指向原始 block；显示列表是 slide，跳转由
 *    [PptxBlockSlideIndexMap] 统一转换，避免把文本块下标误当成幻灯片下标。
 */
internal fun buildDocumentState(
    loaded: LoadedDoc,
    restoreIndex: Int,
    restoreOffset: Int
): DocumentState {
    val blockToc = MdToc.build(loaded.blocks)
    val toc = if (loaded.outline.isNotEmpty()) {
        loaded.outline.map { (page, lvl, title) ->
            TocEntry(
                level = lvl.coerceIn(1, 6),
                text = title,
                // blockIndex 用真实页码：PDF 的第 page 页对应第 page 个 PdfPage 块
                blockIndex = page,
                slug = ""
            )
        }
    } else blockToc
    return DocumentState(
        title = loaded.title,
        blocks = loaded.blocks,
        charCount = loaded.charCount,
        baseDir = loaded.baseDir,
        docUri = loaded.docUri,
        restoreIndex = restoreIndex,
        restoreOffset = restoreOffset,
        toc = toc,
        anchors = MdToc.index(toc),
        searchIndex = SearchIndex.build(loaded.blocks),
        format = loaded.format,
        pageCount = loaded.pageCount,
        encrypted = loaded.encrypted,
        hasTextLayer = loaded.hasTextLayer,
        slides = loaded.slides,
        loading = false
    )
}

/**
 * PPTX 预览没有正文标题 item：LazyColumn 的 item 下标就是 slide 下标，
 * 而目录/搜索/锚点仍使用 ParsedDoc.blocks 下标。该映射以每页开头的 Heading
 * 为页界，覆盖标题本身及该页后续文本/图片块，保证正向跳转与反向目录高亮一致。
 */
internal class PptxBlockSlideIndexMap private constructor(
    private val blockToSlideIndex: IntArray,
    private val slideToBlockIndex: IntArray
) {
    fun slideIndexForBlock(blockIndex: Int): Int {
        if (blockToSlideIndex.isEmpty()) return 0
        return blockToSlideIndex[blockIndex.coerceIn(blockToSlideIndex.indices)]
    }

    fun blockIndexForSlide(slideIndex: Int): Int {
        if (slideToBlockIndex.isEmpty()) return 0
        return slideToBlockIndex[slideIndex.coerceIn(slideToBlockIndex.indices)]
    }

    companion object {
        fun from(blocks: List<MdBlock>, slideCount: Int): PptxBlockSlideIndexMap {
            if (slideCount <= 0) return PptxBlockSlideIndexMap(IntArray(0), IntArray(0))

            val blockToSlide = IntArray(blocks.size)
            val slideToBlock = IntArray(slideCount) { -1 }
            var currentSlide = 0
            var foundSlideHeading = false
            var lastHeadingBlock = 0

            blocks.forEachIndexed { blockIndex, block ->
                if (block is MdBlock.Heading) {
                    if (foundSlideHeading) currentSlide++
                    foundSlideHeading = true
                    lastHeadingBlock = blockIndex
                    slideToBlock[currentSlide.coerceAtMost(slideCount - 1)] = blockIndex
                }
                blockToSlide[blockIndex] = currentSlide.coerceAtMost(slideCount - 1)
            }

            // PPTX 解析器按页生成 Heading。若输入不完整，仍让所有预览页
            // 映射到最近可确认的块，而不是产生越界的 block index。
            if (foundSlideHeading) {
                var lastKnownBlock = 0
                for (slideIndex in slideToBlock.indices) {
                    val headingBlock = slideToBlock[slideIndex]
                    if (headingBlock >= 0) lastKnownBlock = headingBlock
                    else slideToBlock[slideIndex] = lastKnownBlock.coerceAtMost(lastHeadingBlock)
                }
            } else {
                slideToBlock.fill(0)
            }

            return PptxBlockSlideIndexMap(blockToSlide, slideToBlock)
        }
    }
}

/** restoreIndex 已是保存时的 LazyColumn item index；PPTX/普通阅读器均不应二次加标题偏移。 */
internal fun readerHasNavigableContent(blockCount: Int, slideCount: Int?): Boolean =
    slideCount?.let { it > 0 } ?: (blockCount > 0)

internal fun readerRestoreListIndex(
    restoreIndex: Int,
    bodyBlockCount: Int,
    slideCount: Int?
): Int? = if (slideCount != null) {
    if (slideCount <= 0) null else restoreIndex.coerceIn(0, slideCount - 1)
} else {
    restoreIndex.coerceIn(0, bodyBlockCount)
}

/** block 目标到 LazyColumn item：PPTX 使用显式 block→slide 映射。 */
internal fun readerListIndexForBlock(
    blockIndex: Int,
    bodyBlockCount: Int,
    pptxMap: PptxBlockSlideIndexMap?,
    bodyStartBlockIndex: Int = 0
): Int = pptxMap?.slideIndexForBlock(blockIndex)
    ?: (blockIndex - bodyStartBlockIndex + 1).coerceIn(0, bodyBlockCount)

/** 当前 LazyColumn item 对应的目录 block：用于目录高亮和会话可见位置。 */
internal fun readerBlockIndexForListItem(
    listIndex: Int,
    bodyBlockCount: Int,
    pptxMap: PptxBlockSlideIndexMap?,
    bodyStartBlockIndex: Int = 0
): Int = pptxMap?.blockIndexForSlide(listIndex)
    ?: (listIndex - 1 + bodyStartBlockIndex)
        .coerceIn(0, (bodyBlockCount + bodyStartBlockIndex - 1).coerceAtLeast(0))

/** Convert a rendered body index back to its original ParsedDoc block index. */
internal fun readerBlockIndexForBodyItem(
    bodyIndex: Int,
    bodyStartBlockIndex: Int
): Int = bodyIndex + bodyStartBlockIndex

/**
 * 打开失败的会话状态：保留标签、标题取 uri 末段、附上人话错误。
 *
 * 标题只在当前为空时才覆盖 —— 已经加载出标题的文档再失败（例如重试），
 * 不应该被「打开失败」冲掉原有标题。
 */
internal fun failedDocumentState(
    current: DocumentState,
    fallbackTitle: String,
    error: String
): DocumentState = current.copy(
    title = if (current.title.isBlank()) fallbackTitle else current.title,
    loading = false,
    error = error
)
