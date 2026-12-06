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
internal fun ImageView(block: MdBlock.Image, modifier: Modifier, docUri: String?) {
    val context = LocalContext.current
    // 目标宽度按屏宽算：图片最终按 ContentScale.FillWidth 铺满阅读区，
    // 超出屏宽的像素解出来只会占内存，画面上看不出来。
    // 采样率由 ImageSampling 计算（纯函数、可单测），解码走两遍：
    // 第一遍 inJustDecodeBounds 只读尺寸，第二遍按 inSampleSize 真正解码。
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val targetWidthPx = with(density) { screenWidthDp.dp.roundToPx() }
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        null, block.url, docUri, targetWidthPx
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching { decodeSampled(context, docUri, block.url, targetWidthPx) }.getOrNull()
        }
    }
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = block.alt,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().clip(Shapes.card)
            )
        } else {
            // 13.sp / 12.dp 与 Type.body / Sp.m 是同一个值，换成令牌只为去掉散落的数字；
            // 圆角 8.dp 仍在三档圆角之外，保持原值不动（改它属于视觉变更）。
            Text(
                text = "图片未加载（仅支持本地图片）：" + block.url,
                fontSize = Type.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(Sp.m)
            )
        }
        if (block.alt.isNotBlank()) {
            Text(
                text = block.alt,
                fontSize = Type.label,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = Sp.s)
            )
        }
    }
}
/**
 * 按目标宽度采样解码。
 *
 * 存在的理由：直接 decodeStream 会按原图尺寸分配像素，
 * 4000x3000 的拍照图约 48MB，而显示区只有屏宽。
 * 采样率取 2 的幂（BitmapFactory 的硬性要求），由 ImageSampling 统一计算；
 * 取不到尺寸（outWidth <= 0，例如非图片流）时回落为 1，与改造前行为一致。
 */
private fun decodeSampled(
    context: android.content.Context,
    docUri: String?,
    url: String,
    targetWidthPx: Int
): androidx.compose.ui.graphics.ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    com.yg.moduread.data.MdImageResolver.open(context, docUri, url)
        ?.use { input -> BitmapFactory.decodeStream(input, null, bounds) }
    val sample = com.yg.moduread.data.ImageSampling
        .sampleSizeFor(bounds.outWidth, bounds.outHeight, targetWidthPx)
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return com.yg.moduread.data.MdImageResolver.open(context, docUri, url)
        ?.use { input -> BitmapFactory.decodeStream(input, null, options)?.asImageBitmap() }
}
@Composable
internal fun EmbeddedImageView(block: MdBlock.EmbeddedImage, modifier: Modifier) {
    val bitmap = remember(block.bytes) { decodeBitmap(block.bytes) }
    if (bitmap == null) {
        // 解不出来也给出明确提示，而不是留白
        Box(
            modifier
                .fillMaxWidth()
                .clip(Shapes.card)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(Sp.m)
        ) {
            Text(
                text = "图片无法解码" + if (block.alt.isBlank()) "" else "：" + block.alt,
                fontSize = Type.label,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    Column(modifier.fillMaxWidth().padding(bottom = Sp.s)) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = block.alt.ifBlank { null },
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().clip(Shapes.card)
        )
        if (block.alt.isNotBlank()) {
            Text(
                text = block.alt,
                fontSize = Type.label,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = Sp.s)
            )
        }
    }
}
private fun decodeBitmap(bytes: ByteArray): Bitmap? = runCatching {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

/**
 * PDF 页占位。
 *
 * 真正的位图由 PdfPageView 的调用方（ReaderScreen 里的 PdfPageSlot）
 * 通过 PdfRenderer 按需渲染 —— PdfRenderer 非线程安全且必须 close，
 * 不适合放在纯渲染函数里创建。这里只画一个占位框，保证块本身可测量。
 */
@Composable
private fun PdfPageView(block: MdBlock.PdfPage, modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(
                if (block.heightPoints > 0) block.widthPoints.toFloat() / block.heightPoints.toFloat()
                else 0.707f  // A4 近似，防止除零
            )
            .clip(Shapes.card)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Text(
            text = "第 " + (block.pageIndex + 1) + " 页",
            fontSize = Type.label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}
