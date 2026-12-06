package com.socaline.app.ui.components.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Токены стеклянной поверхности: полупрозрачный тон и блик кромки. */
data class GlassStyle(
    val tint: Color,
    val highlight: Color,
)

/** Резервный стиль, если провайдер не задан. */
private val DefaultGlassStyle = GlassStyle(
    tint = Color.White.copy(alpha = 0.50f),
    highlight = Color.White.copy(alpha = 0.28f),
)

/** Текущий стиль стекла — задаётся в SocalineTheme. */
val LocalGlassStyle = staticCompositionLocalOf { DefaultGlassStyle }

@Composable
fun rememberGlassStyle(): GlassStyle = LocalGlassStyle.current

/** Спекулярная кромка «стекла»: диагональный белый блик с затуханием. */
fun specularBorderBrush(highlight: Color): Brush = Brush.linearGradient(
    0f to highlight,
    0.35f to highlight.copy(alpha = highlight.alpha * 0.25f),
    0.7f to highlight.copy(alpha = highlight.alpha * 0.55f),
    1f to highlight.copy(alpha = highlight.alpha * 0.10f),
    start = Offset.Zero,
    end = Offset.Infinite,
)

/** Полупрозрачная панель со спекулярной 1dp-кромкой. */
@Composable
fun Modifier.glassPanel(
    shape: Shape,
    tint: Color = LocalGlassStyle.current.tint,
    @Suppress("UNUSED_PARAMETER") blurRadius: Dp = 16.dp,
): Modifier {
    val glass = LocalGlassStyle.current
    val borderBrush = remember(glass.highlight) { specularBorderBrush(glass.highlight) }
    return this
        .clip(shape)
        .background(tint)
        .border(1.dp, borderBrush, shape)
}

/** Готовая полупрозрачная поверхность-контейнер. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    tint: Color = LocalGlassStyle.current.tint,
    blurRadius: Dp = 28.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.glassPanel(shape, tint, blurRadius)) {
        content()
    }
}

/** Круглая стеклянная кнопка с иконкой. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    iconSize: Dp = 24.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .glassPanel(shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize),
        )
    }
}
