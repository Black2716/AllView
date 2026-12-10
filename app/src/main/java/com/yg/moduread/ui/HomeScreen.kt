package com.yg.moduread.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yg.moduread.data.RecentFile
import com.yg.moduread.format.DocFormat
import kotlin.math.min

/**
 * 首页（主列表）：没有打开文档时的落地页。
 *
 * 改造前这里是「品牌名 + 一句话 + 一个蓝按钮 + 一串光秃秃的文件名」，
 * 名字被截断后完全看不出是什么文件，8 条记录读起来像一段错误日志。
 *
 * 现在的信息层级：
 *   品牌头（AllView + 一句话定位）
 *   → 主操作（打开文件，整宽、48dp 高、带图标）
 *   → 最近打开（每条一张卡片：格式徽标 + 文件名 + 相对时间 + 移除）
 *   → 格式说明（20 种格式不是靠猜的）
 *
 * 行为未变：只有三个既有回调（选文件 / 打开某条 / 忘掉某条），
 * 不新增任何状态或导航；最近文件仍然是最多 8 条，点按后打开并恢复保存的阅读位置。
 */
@Composable
internal fun HomeScreen(
    /** 文档打开失败时的原因；正常首页为 null。 */
    error: String?,
    recent: List<RecentFile>,
    onPickFile: () -> Unit,
    onOpenRecent: (String) -> Unit,
    onForgetRecent: (String) -> Unit
) {
    val ambientPrimary = MaterialTheme.colorScheme.primary
    val ambientSecondary = MaterialTheme.colorScheme.tertiary
    val compact = recent.isNotEmpty()
    val configuration = LocalConfiguration.current
    val shortScreen = configuration.screenHeightDp < 740
    val enlargedSystemText = configuration.fontScale > 1.2f
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind {
                // Static broad color fields give the page a quiet optical environment.
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ambientPrimary.copy(alpha = 0.20f),
                            ambientPrimary.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.15f),
                        radius = size.maxDimension * 0.72f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(ambientSecondary.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.08f, size.height * 0.72f),
                        radius = size.maxDimension * 0.54f
                    )
                )
            }
            // 最近列表始终可滚动；空状态在常规高度与默认字号采用填充布局，矮屏或大字号仍保留滚动
            .then(if (compact || shortScreen || enlargedSystemText) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = ReaderGutter)
            .padding(top = if (compact) Sp.l else Sp.m, bottom = Sp.l)
    ) {
        BrandHeader(compact = compact)
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(Sp.m))
            ErrorBanner(error)
        }

        if (!compact) {
            GlassDocumentArtwork(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(232.dp)
                    .padding(top = Sp.s)
            )
            Spacer(Modifier.height(Sp.xxl + Sp.xxl))

            Text(
                text = "本地文档阅读器",
                modifier = Modifier.fillMaxWidth(),
                fontSize = Type.display,
                lineHeight = (Type.display.value * 1.16f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Start
            )
            Spacer(Modifier.height(Sp.s))
            Text(
                text = "直接打开设备上的文件，无需联网。",
                modifier = Modifier.fillMaxWidth(),
                fontSize = Type.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start
            )
            Spacer(Modifier.weight(1f))
            PrimaryAction(label = "打开文件", onClick = onPickFile, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(Sp.s))
            FormatSupportNote(compact = true)
        } else {
            Spacer(Modifier.height(Sp.xl))
            Text(
                text = "继续阅读",
                fontSize = Type.display,
                lineHeight = (Type.display.value * 1.12f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(Sp.xs))
            Text(
                text = "点按文档，从上次保存的位置继续阅读。",
                fontSize = Type.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(Sp.l))
            SecondaryAction(
                label = "打开文件",
                onClick = onPickFile,
                shape = Shapes.pill,
                tone = GlassTone.HomeShelf
            )

            Spacer(Modifier.height(Sp.xl))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("最近打开")
                Spacer(Modifier.weight(1f))
                Text(
                    text = recent.size.toString() + " 项",
                    fontSize = Type.label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(Sp.s))
            Column(
                Modifier
                    .fillMaxWidth()
                    .glassSurface(shape = Shapes.card, elevation = GlassTokens.surfaceElevation, tone = GlassTone.HomeShelf)
                    .padding(horizontal = Sp.s)
            ) {
                recent.forEachIndexed { index, file ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = Sp.xl, end = Sp.s)
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        )
                    }
                    RecentCard(
                        file = file,
                        onOpen = { onOpenRecent(file.uri) },
                        onForget = { onForgetRecent(file.uri) },
                        showGlass = false
                    )
                }
            }
            Spacer(Modifier.height(Sp.m))
            FormatSupportNote(compact = true)
        }
    }
}

/** 错误提示条：左侧主色竖条 + 文案，复用卡片圆角。 */
@Composable
private fun ErrorBanner(message: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Shapes.card)
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(Sp.m),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(36.dp)
                .clip(Shapes.pill)
                .background(MaterialTheme.colorScheme.error)
        )
        Spacer(Modifier.width(Sp.m))
        Text(
            text = message,
            fontSize = Type.body,
            lineHeight = (Type.body.value * 1.5f).sp,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

@Composable
private fun GlassDocumentArtwork(modifier: Modifier = Modifier, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val blue = scheme.primary
    val pale = scheme.surfaceContainerHighest
    val dark = scheme.surfaceContainerHigh
    val ink = scheme.onSurface
    Canvas(modifier) {
        val scale = if (compact) min(size.width / 300f, size.height / 260f) else min(size.width / 340f, size.height / 320f)
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(blue.copy(alpha = if (compact) 0.18f else 0.23f), Color.Transparent),
                center = center,
                radius = min(size.width, size.height) * 0.48f
            ),
            radius = min(size.width, size.height) * 0.48f,
            center = center
        )

        fun documentPath(): Path = Path().apply {
            moveTo(-62f, -108f)
            lineTo(14f, -108f)
            lineTo(65f, -57f)
            lineTo(65f, 91f)
            cubicTo(65f, 102f, 58f, 109f, 47f, 109f)
            lineTo(-53f, 109f)
            cubicTo(-63f, 109f, -68f, 103f, -68f, 93f)
            lineTo(-68f, -92f)
            cubicTo(-68f, -103f, -73f, -108f, -62f, -108f)
            close()
        }
        val page = documentPath()

        fun drawPage(rotation: Float, dx: Float, dy: Float, alpha: Float) {
            withTransform({
                translate(center.x + dx * scale, center.y + dy * scale)
                rotate(rotation)
                scale(scale, scale * 0.82f, pivot = Offset.Zero)
            }) {
                drawPath(
                    page,
                    brush = Brush.linearGradient(
                        listOf(pale.copy(alpha = 0.46f * alpha), blue.copy(alpha = 0.22f * alpha), dark.copy(alpha = 0.56f * alpha)),
                        start = Offset(-70f, -110f),
                        end = Offset(70f, 110f)
                    )
                )
                drawPath(page, color = blue.copy(alpha = 0.44f * alpha), style = Stroke(width = 1.65f, cap = StrokeCap.Round))
                val fold = Path().apply {
                    moveTo(14f, -108f)
                    lineTo(14f, -70f)
                    cubicTo(14f, -62f, 19f, -57f, 27f, -57f)
                    lineTo(65f, -57f)
                }
                drawPath(fold, color = pale.copy(alpha = 0.9f * alpha), style = Stroke(width = 1.25f))
            }
        }

        if (!compact) {
            drawPage(rotation = -17f, dx = -31f, dy = 4f, alpha = 0.68f)
            drawPage(rotation = 13f, dx = 29f, dy = 2f, alpha = 0.68f)
        }
        withTransform({
            translate(center.x, center.y + if (compact) 0f else 4f * scale)
            rotate(if (compact) -4f else -5f)
            scale(if (compact) scale * 0.9f else scale * 1.25f, if (compact) scale * 0.9f else scale * 0.82f, pivot = Offset.Zero)
        }) {
            val sheet = documentPath()
            withTransform({
                translate(2f * scale, 5f * scale)
            }) {
                drawPath(sheet, color = ink.copy(alpha = if (compact) 0.08f else 0.11f))
            }
            drawPath(
                sheet,
                brush = Brush.linearGradient(
                    listOf(pale.copy(alpha = 0.88f), blue.copy(alpha = 0.30f), dark.copy(alpha = 0.72f)),
                    start = Offset(-72f, -110f),
                    end = Offset(72f, 110f)
                )
            )
            drawPath(sheet, color = pale.copy(alpha = 0.86f), style = Stroke(width = if (compact) 2f else 2.2f))
            val fold = Path().apply {
                moveTo(14f, -108f)
                lineTo(14f, -70f)
                cubicTo(14f, -62f, 19f, -57f, 27f, -57f)
                lineTo(65f, -57f)
                close()
            }
            drawPath(fold, brush = Brush.linearGradient(listOf(pale.copy(alpha = 0.82f), blue.copy(alpha = 0.42f)), start = Offset(14f, -108f), end = Offset(65f, -57f)))
            drawPath(fold, color = pale.copy(alpha = 0.76f), style = Stroke(width = 1.2f))
            if (!compact) {
                val lines = listOf(-14f to 40f, 3f to 20f, 20f to 42f, 37f to -2f)
                lines.forEach { (y, halfWidth) ->
                    drawLine(
                        color = ink.copy(alpha = 0.50f),
                        start = Offset(-39f, y),
                        end = Offset(-39f + halfWidth * 2f, y),
                        strokeWidth = 3.2f,
                        cap = StrokeCap.Round
                    )
                }
                drawLine(
                    brush = Brush.linearGradient(listOf(Color.Transparent, pale.copy(alpha = 0.96f), Color.Transparent)),
                    start = Offset(-42f, -89f),
                    end = Offset(42f, -89f),
                    strokeWidth = 2.1f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    brush = Brush.linearGradient(listOf(Color.Transparent, pale.copy(alpha = 0.82f), Color.Transparent)),
                    start = Offset(-40f, 99f),
                    end = Offset(39f, 99f),
                    strokeWidth = 2.4f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/** 品牌头：保持定位文案；最近文件状态使用紧凑的玻璃文档标记。 */
@Composable
private fun BrandHeader(compact: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "AllView",
            fontSize = Type.title,
            lineHeight = (Type.heading.value * 1.2f).sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.weight(1f))
        if (compact) {
            GlassDocumentArtwork(Modifier.size(48.dp), compact = true)
        }
    }
}

/**
 * 最近打开的一条：格式徽标 + 文件名 + 相对时间 + 移除键。
 *
 * 改造前每条只有文件名和 11sp 的时间，删掉「是什么文件」这层信息 ——
 * 而阅读器最需要先知道的就是格式（PDF 与 Markdown 的阅读方式完全不同）。
 * 徽标文字由文件名后缀推导（DocFormat.detect），不新增任何存储字段。
 */
@Composable
private fun RecentCard(
    file: RecentFile,
    onOpen: () -> Unit,
    onForget: () -> Unit,
    showGlass: Boolean = true
) {
    val format = DocFormat.detect(file.name, null)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (showGlass) Modifier.glassSurface(shape = Shapes.card, elevation = Elevation.flat)
                else Modifier
            )
            .clickable(onClick = onOpen)
            .padding(start = Sp.s, end = Sp.xs, top = Sp.xs, bottom = Sp.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TypeBadge(text = badgeOf(format), tint = tintOf(format), modifier = Modifier.size(40.dp))
        Spacer(Modifier.width(Sp.m))
        Column(
            Modifier
                .weight(1f)
                .padding(vertical = 2.dp)
        ) {
            Text(
                text = file.name,
                fontSize = Type.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = formatLabel(format) + " · " + relativeTime(file.openedAt),
                fontSize = Type.label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconAction(
            description = "从最近打开中移除",
            onClick = onForget,
            draw = { tint -> MiIcons.Close(tint, 14.dp) }
        )
    }
}

/** 以文字说明格式范围，避免额外卡片抢走首页主视觉。 */
@Composable
private fun FormatSupportNote(compact: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = "支持 PDF、Word、Excel、PPTX、EPUB、Markdown 等格式",
            modifier = Modifier.widthIn(max = 280.dp),
            fontSize = Type.caption,
            lineHeight = (Type.caption.value * 1.55f).sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (compact) 0.78f else 0.86f),
            textAlign = TextAlign.Center
        )
    }
}

/** 徽标上的两三个字符，够认出格式即可。 */
private fun badgeOf(format: DocFormat): String = when (format) {
    DocFormat.MARKDOWN -> "MD"
    DocFormat.TXT -> "TXT"
    DocFormat.LOG -> "LOG"
    DocFormat.CSV -> "CSV"
    DocFormat.JSON -> "{}"
    DocFormat.XML -> "XML"
    DocFormat.YAML -> "YML"
    DocFormat.INI -> "INI"
    DocFormat.SUBTITLE -> "SRT"
    DocFormat.RTF -> "RTF"
    DocFormat.EPUB -> "EPUB"
    DocFormat.DOCX, DocFormat.DOC_LEGACY -> "DOC"
    DocFormat.ODT -> "ODT"
    DocFormat.HTML -> "HTML"
    DocFormat.XLSX -> "XLS"
    DocFormat.PPTX -> "PPT"
    DocFormat.PDF -> "PDF"
    DocFormat.CODE -> "CODE"
    DocFormat.UNSUPPORTED -> "FILE"
}

/** 徽标底色：文档类走主色，表格/幻灯片走次色，其余走第三色。 */
@Composable
private fun tintOf(format: DocFormat) = when (format) {
    DocFormat.XLSX, DocFormat.CSV, DocFormat.PPTX -> MaterialTheme.colorScheme.tertiary
    DocFormat.PDF, DocFormat.DOCX, DocFormat.DOC_LEGACY, DocFormat.ODT, DocFormat.EPUB ->
        MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.primary
}

/** 最近的相对时间：不引第三方时间库，按粗粒度分档。 */
internal fun relativeTime(epochMillis: Long): String {
    val delta = System.currentTimeMillis() - epochMillis
    if (delta < 0) return "刚刚"
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        delta < minute -> "刚刚"
        delta < hour -> (delta / minute).toString() + " 分钟前"
        delta < day -> (delta / hour).toString() + " 小时前"
        delta < 7 * day -> (delta / day).toString() + " 天前"
        else -> (delta / (7 * day)).toString() + " 周前"
    }
}
