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

@Composable
internal fun MdText(
    text: AnnotatedString,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
    textAlign: TextAlign = TextAlign.Start,
    color: Color? = null,
    onAnchor: (String) -> Unit = {},
    onLongPress: (() -> Unit)? = null
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    // 用 rememberUpdatedState 拿最新回调与布局结果：
    // 若把它们作为 pointerInput 的 key，每次 onTextLayout 都会重启协程并重建事件循环，
    // 长文档滚动会持续掉帧。
    val latestLayout = rememberUpdatedState(layout)
    val latestOnAnchor = rememberUpdatedState(onAnchor)
    val latestOnLongPress = rememberUpdatedState(onLongPress)

    // 点击识别：只在 Final 阶段观察事件。
    //
    // 这是滚动流畅的关键 —— Main 阶段会抢在父级 LazyColumn 的滚动之前拿到事件，
    // 导致整份文档滑不动（实测滑动完全无响应）。Final 阶段等子级都处理完再看，
    // 既不影响滚动与文本选择，也能取到抬起坐标做 URL 命中。
    val tapModifier = Modifier.pointerInput(text) {
        val slop = viewConfiguration.touchSlop
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                val startOffset = down.position
                var moved = false
                var up: PointerInputChange? = null
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - startOffset).getDistance() > slop) moved = true
                    if (!change.pressed) { up = change; break }
                }
                if (!moved && up != null) {
                    val result = latestLayout.value
                    if (result != null) {
                        val offset = result.getOffsetForPosition(up.position)
                        text.getStringAnnotations("URL", offset, offset)
                            .firstOrNull()
                            ?.let { annotation -> latestOnAnchor.value(annotation.item) }
                    }
                }
            }
        }
    }

    // 长按：交给 detectTapGestures，它本身不消费移动事件。
    // 仅在需要长按（正文段落）时挂载，标题/表格等不挂，避免无谓的手势节点。
    val longPressModifier = if (onLongPress != null) {
        Modifier.pointerInput(text) {
            detectTapGestures(
                onLongPress = { latestOnLongPress.value?.invoke() },
                onTap = {}
            )
        }
    } else {
        Modifier
    }

    Text(
        text = text,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        textAlign = textAlign,
        color = color ?: MaterialTheme.colorScheme.onBackground,
        onTextLayout = { layout = it },
        modifier = modifier.then(tapModifier).then(longPressModifier)
    )
}
internal fun buildCodeHighlight(
    code: String,
    language: String?,
    colors: Map<TokenKind, Color>
): AnnotatedString {
    if (!CodeHighlighter.supports(language)) return AnnotatedString(code)
    val tokens = CodeHighlighter.tokenize(code, language)
    if (tokens.isEmpty()) return AnnotatedString(code)
    return buildAnnotatedString {
        tokens.forEach { token ->
            val color = colors[token.kind]
            if (token.kind == TokenKind.PLAIN || color == null) {
                append(token.text)
            } else {
                withStyle(
                    SpanStyle(
                        color = color,
                        fontWeight = if (token.kind == TokenKind.KEYWORD) FontWeight.Medium
                        else FontWeight.Normal
                    )
                ) { append(token.text) }
            }
        }
    }
}
@Composable
internal fun syntaxColors(): Map<TokenKind, Color> {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) mapOf(
        TokenKind.PLAIN to Color(0xFFD6D6D6),
        TokenKind.KEYWORD to Color(0xFF7AA2F7),
        TokenKind.STRING to Color(0xFF9ECE6A),
        TokenKind.COMMENT to Color(0xFF6B7089),
        TokenKind.NUMBER to Color(0xFFE0AF68),
        TokenKind.FUNCTION to Color(0xFF7DCFFF)
    ) else mapOf(
        TokenKind.PLAIN to Color(0xFF24292F),
        TokenKind.KEYWORD to Color(0xFF2F6FEB),
        TokenKind.STRING to Color(0xFF116329),
        TokenKind.COMMENT to Color(0xFF8C959F),
        TokenKind.NUMBER to Color(0xFF953800),
        TokenKind.FUNCTION to Color(0xFF0550AE)
    )
}
