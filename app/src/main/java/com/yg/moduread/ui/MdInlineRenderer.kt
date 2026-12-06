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

/**
 * 行内样式拼装：粗体/斜体/行内代码/链接由 AnnotatedString 承载。
 *
 * remember 的理由：正文块每次重组（滚动、字号变化、主题切换）都会走到这里，
 * 而 buildAnnotatedString 要遍历全部 inline 节点并逐个 push/pop 样式。
 * 样式只由三个颜色决定，颜色不变时没必要重建同一份字符串。
 * 注意 AnnotatedString 按内容比较，Text 本来就不会因此重绘 ——
 * 这里省下的是每帧的对象分配与 GC 压力，不是重绘。
 */
/** 纯函数版本：颜色由调用方给定，供上面缓存、也便于单独测试。 */
internal fun buildInlineWithColors(
    inlines: List<MdInline>,
    linkColor: Color,
    codeBg: Color,
    codeColor: Color
): AnnotatedString = buildAnnotatedString {
    appendInlines(inlines, linkColor, codeBg, codeColor)
}
private fun AnnotatedString.Builder.appendInlines(
    inlines: List<MdInline>,
    linkColor: Color,
    codeBg: Color,
    codeColor: Color
) {
    inlines.forEach { item ->
        when (item) {
            is MdInline.Text -> append(item.text)

            is MdInline.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, color = codeColor)
            ) {
                append(" " + item.text + " ")
            }

            is MdInline.Emph -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInlines(item.children, linkColor, codeBg, codeColor)
            }

            is MdInline.Strong -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInlines(item.children, linkColor, codeBg, codeColor)
            }

            is MdInline.Link -> {
                pushStringAnnotation("URL", item.url)
                withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                    appendInlines(item.children, linkColor, codeBg, codeColor)
                }
                pop()
            }

            is MdInline.InlineImage -> withStyle(SpanStyle(color = linkColor)) { append("[图片]") }

            // 行内公式：能线性化的走 Unicode（σ、μₜ、x² 直接融入正文），
            // 含分式等无法线性化的结构才退回等宽原文
            is MdInline.InlineMath -> {
                val plain = com.yg.moduread.md.LatexText.unicode(item.latex)
                if (plain != null) {
                    append(plain)
                } else {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor)) {
                        append(item.latex)
                    }
                }
            }

            MdInline.Break -> append("\n")
        }
    }
}
