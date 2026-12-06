package com.yg.moduread.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.luminance
import com.yg.moduread.md.CodeHighlighter
import com.yg.moduread.md.MdAlign
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import com.yg.moduread.md.MdTableCell
import com.yg.moduread.md.TokenKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val COLUMN_WIDTH_DP = 140
@Composable
internal fun TableView(block: MdBlock.Table, baseFontSize: Float, modifier: Modifier) {
    val columns = maxOf(block.head.size, block.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    val cellFont = baseFontSize * 0.82f
    // 列宽必须由「整张表」统一决定，不能每列各自按内容撑开 ——
    // 那样同一列在不同行宽窄不同，行列必然对不齐（这是用户反馈的核心问题）。
    //
    // 策略：
    //  - 列数 ≤ 4：按内容加权，占满屏宽，不横向滚动
    //  - 列数 > 4：每列固定宽度，整表横向滚动；所有行共用同一套宽度
    val fits = columns <= 4
    val weights = remember(block) { columnWeights(block, columns) }
    val fixedCellWidth = if (fits) 0.dp else COLUMN_WIDTH_DP.dp

    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (fits) Modifier else Modifier.horizontalScroll(rememberScrollState()))
    ) {
        TableRowView(block.head, columns, cellFont, fits, weights, fixedCellWidth, header = true)
        block.rows.forEach { row ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = Alpha.hairline))
            )
            TableRowView(row, columns, cellFont, fits, weights, fixedCellWidth, header = false)
        }
    }
}
private fun columnWeights(block: MdBlock.Table, columns: Int): List<Float> {
    val averages = (0 until columns).map { c ->
        val cells = (listOf(block.head) + block.rows).mapNotNull { it.getOrNull(c) }
        val total = cells.sumOf { cell -> plainTextOf(cell).length }
        total.toFloat() / maxOf(cells.size, 1)
    }
    return averages.map { it.coerceIn(4f, 22f) }
}
private fun plainTextOf(cell: MdTableCell): String = buildString {
    fun walk(items: List<MdInline>) {
        items.forEach {
            when (it) {
                is MdInline.Text -> append(it.text)
                is MdInline.Code -> append(it.text)
                is MdInline.Emph -> walk(it.children)
                is MdInline.Strong -> walk(it.children)
                is MdInline.Link -> walk(it.children)
                is MdInline.InlineImage -> append(it.alt)
                is MdInline.InlineMath -> append(it.latex)
                MdInline.Break -> append(' ')
            }
        }
    }
    walk(cell.inlines)
}
@Composable
private fun TableRowView(
    cells: List<MdTableCell>,
    columns: Int,
    cellFont: Float,
    fits: Boolean,
    weights: List<Float>,
    /** 非 fits 模式下每列的固定宽度；所有行共用，保证上下对齐。 */
    fixedCellWidth: androidx.compose.ui.unit.Dp,
    header: Boolean
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (header) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier)
            .padding(vertical = 9.dp)
    ) {
        for (c in 0 until columns) {
            val cell = cells.getOrNull(c)
            val align = when (cell?.align) {
                MdAlign.CENTER -> TextAlign.Center
                MdAlign.RIGHT -> TextAlign.End
                else -> TextAlign.Start
            }
            MdText(
                text = cell?.let { buildInline(it.inlines) } ?: AnnotatedString(""),
                fontSize = cellFont.sp,
                lineHeight = (cellFont * 1.5f).sp,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = align,
                // 两种模式都用「确定的宽度」：
                // fits 用 weight（同一行内按权重分屏宽，所有行一致）；
                // 非 fits 用固定 dp（所有行同一列同宽，横向滚动时整体平移）。
                modifier = if (fits) {
                    Modifier.weight(weights.getOrElse(c) { 1f }).padding(horizontal = 8.dp)
                } else {
                    Modifier.width(fixedCellWidth).padding(horizontal = 10.dp)
                }
            )
        }
    }
}
