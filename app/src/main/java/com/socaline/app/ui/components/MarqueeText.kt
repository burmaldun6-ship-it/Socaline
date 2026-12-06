package com.socaline.app.ui.components

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** Скорость бесконечной бегущей строки (24/7), dp/сек. */
private val MarqueeVelocity = 42.dp
/** Зазор между повторами названия в бесконечной ленте. */
private val MarqueeLoopGap = 44.dp

/**
 * Текст с БЕСКОНЕЧНОЙ бегущей строкой: если название не влезает в отведённую ширину,
 * оно прокручивается непрерывно (без паузы между проходами), чтобы его всегда
 * можно было рассмотреть. Текст, влезающий целиком, рисуется статично.
 *
 * Перф: анимация целиком в фазе отрисовки (offset читается внутри drawWithContent),
 * ни одной рекомпозиции или перемера на кадр; текст замеряется один раз.
 */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = 1
) {
    val resolvedColor = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 2)

    // Замер без ограничения ширины: узнаём полную длину строки (single-line).
    val layout = remember(text, style, resolvedColor, density, maxLines) {
        textMeasurer.measure(
            text = AnnotatedString(text),
            style = style.copy(color = resolvedColor),
            overflow = TextOverflow.Clip,
            softWrap = false,
            maxLines = maxLines,
            constraints = Constraints(maxWidth = Constraints.Infinity)
        )
    }

    val textWidthPx = layout.size.width.toFloat()
    val gapPx = with(density) { MarqueeLoopGap.toPx() }
    val speedPxPerSec = with(density) { MarqueeVelocity.toPx() }
    val loopTotalPx = textWidthPx + gapPx

    val scrollPx = remember { mutableFloatStateOf(0f) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    val isOverflowing = textWidthPx > viewportWidthPx + 0.5f && viewportWidthPx > 0

    // Непрерывный цикл прокрутки: строка едет 24/7, пока не помещается.
    LaunchedEffect(isOverflowing, loopTotalPx, speedPxPerSec) {
        if (!isOverflowing || loopTotalPx <= 0f) {
            scrollPx.floatValue = 0f
            return@LaunchedEffect
        }
        var lastFrameNanos = 0L
        while (true) {
            withInfiniteAnimationFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dtSec = (frameNanos - lastFrameNanos) / 1_000_000_000f
                    scrollPx.floatValue = (scrollPx.floatValue + dtSec * speedPxPerSec) % loopTotalPx
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { viewportWidthPx = it.width }
            .drawWithContent {
                if (textWidthPx <= 0f) return@drawWithContent
                if (!isOverflowing) {
                    // Влезает целиком — обычный статичный текст.
                    drawText(layout)
                } else {
                    // Бесконечная лента: две копии текста гонятся по кругу без паузы.
                    val offset = scrollPx.floatValue % loopTotalPx
                    val tailEnd = -offset + textWidthPx
                    if (tailEnd > 0f) {
                        drawText(layout, topLeft = Offset(-offset, 0f))
                    }
                    val secondHead = tailEnd + gapPx
                    if (secondHead < size.width) {
                        drawText(layout, topLeft = Offset(secondHead, 0f))
                    }
                }
            }
            .height(with(density) { layout.size.height.toDp() })
    )
}
