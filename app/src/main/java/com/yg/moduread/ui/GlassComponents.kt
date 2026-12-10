package com.yg.moduread.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shared glass material treatment: translucent tint, fine outline and restrained elevation. */
enum class GlassTone { Surface, Accent, Overlay, Panel, HomeShelf }

private fun Color.isDarkGlassSurface(): Boolean =
    luminance() < GlassTokens.darkSurfaceLuminanceThreshold

/** Shared fill selection for glass surfaces and Material 3 sheets. */
@Composable
internal fun glassFillColor(tone: GlassTone = GlassTone.Surface): Color {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.isDarkGlassSurface()
    return when (tone) {
        GlassTone.Accent -> scheme.primary.copy(alpha = GlassTokens.accentFillAlpha)
        GlassTone.Surface -> scheme.surfaceContainerLow.copy(
            alpha = if (dark) GlassTokens.darkFillAlpha else GlassTokens.lightFillAlpha
        )
        GlassTone.Overlay -> scheme.surfaceContainerLow.copy(
            alpha = if (dark) GlassTokens.darkOverlayFillAlpha else GlassTokens.lightOverlayFillAlpha
        )
        // Opaque inset plane: gives grouped controls a quiet surface without exposing
        // text beneath them or introducing a second rectangular content background.
        GlassTone.Panel -> scheme.surfaceContainerHigh
        GlassTone.HomeShelf -> scheme.surfaceContainerLow.copy(alpha = GlassTokens.homeShelfFillAlpha)
    }
}

/**
 * Apply the app's single glass material to a surface.
 * shape controls clipping/outline, elevation is zero for flat scrolling surfaces,
 * and Accent uses the brand primary for emphasized controls.
 */
@Composable
fun Modifier.glassSurface(
    shape: RoundedCornerShape = Shapes.card,
    elevation: Dp = GlassTokens.surfaceElevation,
    tone: GlassTone = GlassTone.Surface
): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.isDarkGlassSurface()
    val strokeAlpha = if (dark) GlassTokens.darkStrokeAlpha else GlassTokens.lightStrokeAlpha
    val highlightAlpha = if (dark) GlassTokens.darkEdgeHighlightAlpha else GlassTokens.edgeHighlightAlpha
    val fill = glassFillColor(tone)
    val homeShelfBrush = if (tone == GlassTone.HomeShelf) {
        val shelfColors = if (dark) {
            listOf(
                scheme.surfaceContainerHigh,
                scheme.primary.copy(alpha = GlassTokens.homeShelfDarkAccentAlpha).compositeOver(scheme.surfaceContainerLow),
                scheme.surfaceContainerLow
            )
        } else {
            listOf(
                scheme.primary.copy(alpha = GlassTokens.homeShelfLightAccentStartAlpha).compositeOver(scheme.surface),
                scheme.primary.copy(alpha = GlassTokens.homeShelfLightAccentMiddleAlpha).compositeOver(scheme.surface),
                scheme.primary.copy(alpha = GlassTokens.homeShelfLightAccentEndAlpha).compositeOver(scheme.surface)
            )
        }
        Brush.linearGradient(shelfColors)
    } else {
        null
    }
    val rim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = highlightAlpha + strokeAlpha * (1f - highlightAlpha)),
            scheme.primary.copy(alpha = if (dark) GlassTokens.rimDarkAccentAlpha else GlassTokens.rimLightAccentAlpha),
            Color.White.copy(alpha = strokeAlpha)
        )
    )
    val specular = Brush.horizontalGradient(
        colors = listOf(
            Color.Transparent,
            Color.White.copy(alpha = highlightAlpha * GlassTokens.specularHighlightMultiplier),
            Color.White.copy(alpha = highlightAlpha * GlassTokens.specularHighlightMultiplier),
            Color.Transparent
        )
    )
    // Modifier.blur blurs the foreground layer, not the backdrop. Use a low-cost tinted fill,
    // directional rim, specular edge and elevation on every API; never allocate an offscreen blur.
    val clipped = this.shadow(elevation, shape, clip = false).clip(shape)
    val filled = if (homeShelfBrush != null) {
        clipped.background(homeShelfBrush, shape)
    } else {
        clipped.background(fill, shape)
    }
    return filled
        .border(Hairline, rim, shape)
        .drawWithCache {
            val lineWidth = Hairline.toPx()
            val inset = minOf(GlassTokens.specularInset.toPx(), size.width / 3f)
            onDrawWithContent {
                drawContent()
                if (size.width > inset * 2f) {
                    drawLine(
                        brush = specular,
                        start = Offset(inset, lineWidth),
                        end = Offset(size.width - inset, lineWidth),
                        strokeWidth = lineWidth
                    )
                }
            }
        }
}
