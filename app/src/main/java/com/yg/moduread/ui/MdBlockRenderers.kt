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
internal fun RuleLine(modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline)
    )
}
@Composable
internal fun HeadingView(
    block: MdBlock.Heading,
    baseFontSize: Float,
    modifier: Modifier,
    onAnchor: (String) -> Unit
) {
    // 层级靠「字号 + 行高 + 字重 + 段前距」四件套区分，
    // 而不是只缩字号 —— 改造前 H2 与 H3 只差 0.22 倍，视觉上分不开。
    val spec = when (block.level) {
        1 -> HeadingSpec(1.75f, 1.25f, FontWeight.Bold, 28.dp, 12.dp)
        2 -> HeadingSpec(1.40f, 1.30f, FontWeight.SemiBold, 24.dp, 10.dp)
        3 -> HeadingSpec(1.18f, 1.35f, FontWeight.SemiBold, 18.dp, 8.dp)
        4 -> HeadingSpec(1.05f, 1.40f, FontWeight.Medium, 14.dp, 6.dp)
        else -> HeadingSpec(1.00f, 1.45f, FontWeight.Medium, 12.dp, 4.dp)
    }
    val secondary = block.level >= 5

    Column(
        modifier
            .fillMaxWidth()
            .padding(top = spec.topPad, bottom = spec.bottomPad)
    ) {
        MdText(
            text = buildInline(block.content),
            fontSize = (baseFontSize * spec.scale).sp,
            lineHeight = (baseFontSize * spec.scale * spec.lineHeightScale).sp,
            fontWeight = spec.weight,
            color = if (secondary) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onBackground,
            onAnchor = onAnchor
        )
        // H1 用强调色短横收尾；H2 用通栏发丝线，把大节和亲子节分开
        when (block.level) {
            1 -> {
                Spacer(Modifier.height(Sp.m))
                Box(
                    Modifier
                        .width(40.dp)
                        .height(3.dp)
                        .clip(Shapes.chip)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            2 -> {
                Spacer(Modifier.height(Sp.s))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
    }
}
private data class HeadingSpec(
    val scale: Float,
    val lineHeightScale: Float,
    val weight: FontWeight,
    val topPad: androidx.compose.ui.unit.Dp,
    val bottomPad: androidx.compose.ui.unit.Dp
)

@Composable
internal fun QuoteView(
    block: MdBlock.Quote,
    baseFontSize: Float,
    modifier: Modifier,
    docUri: String?,
    onAnchor: (String) -> Unit
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 6.dp)
    ) {
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .clip(Shapes.chip)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = Alpha.decorative))
        )
        Column(Modifier.padding(start = Sp.l).fillMaxWidth()) {
            block.children.forEach { child ->
                MdBlockView(
                    block = child,
                    baseFontSize = baseFontSize * 0.97f,
                    compact = true,
                    docUri = docUri,
                    onAnchor = onAnchor
                )
            }
        }
    }
}
@Composable
internal fun ListView(
    block: MdBlock.ListBlock,
    baseFontSize: Float,
    modifier: Modifier,
    docUri: String?,
    onAnchor: (String) -> Unit
) {
    Column(modifier.fillMaxWidth().padding(bottom = baseFontSize.dp * 0.4f)) {
        block.items.forEachIndexed { index, item ->
            // 任务项用方框代替项目符号；其它项保持原样
            val task = block.taskStates.getOrNull(index)
            Row(Modifier.fillMaxWidth().padding(vertical = if (block.tight) 1.dp else 3.dp)) {
                if (task != null) {
                    TaskCheckbox(
                        checked = task,
                        baseFontSize = baseFontSize,
                        modifier = Modifier.widthIn(min = baseFontSize.dp * 1.5f)
                    )
                } else {
                    Text(
                        text = if (block.ordered) (block.start + index).toString() + "." else "•",
                        fontSize = baseFontSize.sp,
                        lineHeight = (baseFontSize * LINE_HEIGHT_RATIO).sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(min = baseFontSize.dp * 1.5f)
                    )
                }
                Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
                    item.forEach { child ->
                        MdBlockView(
                            block = child,
                            baseFontSize = baseFontSize,
                            compact = true,
                            docUri = docUri,
                            onAnchor = onAnchor
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun TaskCheckbox(checked: Boolean, baseFontSize: Float, modifier: Modifier = Modifier) {
    val tint = if (checked) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        MiIcons.TaskBox(
            checked = checked,
            tint = tint,
            size = (baseFontSize * 0.82f).dp
        )
    }
}
@Composable
internal fun CodeView(block: MdBlock.CodeBlock, baseFontSize: Float, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = Sp.s)
            .clip(Shapes.card)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = Sp.m)
    ) {
        // 语言标签从「独占一行」改成右上角小胶囊，省一行高度
        block.language?.let { lang ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = Sp.s),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = lang,
                    fontSize = Type.label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(Shapes.chip)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        SelectionContainer {
            val colors = syntaxColors()
            Text(
                text = buildCodeHighlight(block.code, block.language, colors),
                fontSize = (baseFontSize * 0.86f).sp,
                lineHeight = (baseFontSize * 0.86f * 1.55f).sp,
                fontFamily = FontFamily.Monospace,
                color = colors.getValue(TokenKind.PLAIN),
                softWrap = false,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            )
        }
    }
}
