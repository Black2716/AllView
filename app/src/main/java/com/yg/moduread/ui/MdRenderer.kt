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

/** 正文行高：1.75 是中文长文阅读的舒适区间。 */
internal const val LINE_HEIGHT_RATIO = 1.75f

/** 宽表格（>4 列）的每列固定宽度。所有行共用，保证上下对齐。 */
private const val COLUMN_WIDTH_DP = 140

@Composable
fun MdBlockView(
    block: MdBlock,
    baseFontSize: Float,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    docUri: String? = null,
    /** 链接点击：上层按 [MdDocResolver] 分派锚点 / 兄弟文档 / 外部浏览器。 */
    onAnchor: (String) -> Unit = {},
    /** 长按正文：用于加书签。参数是块自身（上层据此取摘要）。 */
    onLongPress: (() -> Unit)? = null,
    /** PDF 页点击回调。 */
    onOpenPdfViewer: (android.graphics.Bitmap, String) -> Unit = { _, _ -> }
) {
    when (block) {
        is MdBlock.Heading -> HeadingView(block, baseFontSize, modifier, onAnchor)
        is MdBlock.Para -> MdText(
            text = buildInline(block.content),
            fontSize = baseFontSize.sp,
            lineHeight = (baseFontSize * LINE_HEIGHT_RATIO).sp,
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = if (compact) 2.dp else baseFontSize.dp * 0.7f),
            onAnchor = onAnchor,
            onLongPress = onLongPress
        )

        is MdBlock.Quote -> QuoteView(block, baseFontSize, modifier, docUri, onAnchor)
        is MdBlock.ListBlock -> ListView(block, baseFontSize, modifier, docUri, onAnchor)
        is MdBlock.CodeBlock -> CodeView(block, baseFontSize, modifier)
        is MdBlock.Table -> TableView(block, baseFontSize, modifier)
        is MdBlock.Math -> MathView(
            latex = block.latex,
            baseFontSize = baseFontSize,
            display = block.display,
            modifier = modifier
        )

        is MdBlock.Image -> ImageView(block, modifier, docUri)
        is MdBlock.EmbeddedImage -> EmbeddedImageView(block, modifier)
        is MdBlock.PdfPage -> PdfPageSlot(block, docUri, modifier, onOpenPdfViewer)
        is MdBlock.Rule -> RuleLine(modifier)
    }
}


@Composable
fun buildInline(inlines: List<MdInline>): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val codeColor = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(inlines, linkColor, codeBg, codeColor) {
        buildInline(inlines, linkColor, codeBg, codeColor)
    }
}

/** 纯函数版本：颜色由调用方给定，供上面缓存、也便于单独测试。 */
internal fun buildInline(
    inlines: List<MdInline>,
    linkColor: Color,
    codeBg: Color,
    codeColor: Color
): AnnotatedString = buildInlineWithColors(inlines, linkColor, codeBg, codeColor)
