package com.socaline.app.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.socaline.app.core.storage.SettingsRepository
import com.socaline.app.ui.components.glass.GlassStyle
import com.socaline.app.ui.components.glass.LocalGlassStyle

/** AMOLED-основа: чистый чёрный для фонов (AGENTS.md — тёмная AMOLED тема). */
val PureBlack = Color(0xFF000000)

/** Фирменный SoundCloud-оранжевый — акцент fallback-схемы для устройств без dynamic color. */
private val ScOrange = Color(0xFFFF5500)

/** Глубокие AMOLED-ступени поверхностей: от чёрного до едва заметного тона. */
private val AmoledLowest = Color(0xFF050505)
private val AmoledLow = Color(0xFF0A0A0A)
private val AmoledContainer = Color(0xFF101010)
private val AmoledHigh = Color(0xFF171717)
private val AmoledHighest = Color(0xFF1F1F1F)

/** Полная M3-схема вокруг фирменного оранжевого — fallback (API < 31). */
private val SocalineDarkColors = darkColorScheme(
    primary = ScOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5C2000),
    onPrimaryContainer = Color(0xFFFFDCC2),
    inversePrimary = Color(0xFFFFB68F),
    secondary = Color(0xFFFFB694),
    onSecondary = Color(0xFF542000),
    secondaryContainer = Color(0xFF77350D),
    onSecondaryContainer = Color(0xFFFFDCC2),
    tertiary = Color(0xFFFFB4A9),
    onTertiary = Color(0xFF5C1610),
    tertiaryContainer = Color(0xFF7D2F24),
    onTertiaryContainer = Color(0xFFFFDAD4),
    background = PureBlack,
    onBackground = Color(0xFFF5EFE9),
    surface = PureBlack,
    onSurface = Color(0xFFF5EFE9),
    surfaceVariant = AmoledHighest,
    onSurfaceVariant = Color(0xFFD3C4BC),
    surfaceDim = Color(0xFF060404),
    surfaceBright = Color(0xFF3B3129),
    surfaceContainerLowest = AmoledLowest,
    surfaceContainerLow = AmoledLow,
    surfaceContainer = AmoledContainer,
    surfaceContainerHigh = AmoledHigh,
    surfaceContainerHighest = AmoledHighest,
    outline = Color(0xFF9C8F86),
    outlineVariant = Color(0xFF52443C),
    scrim = PureBlack,
    inverseSurface = Color(0xFFF5EFE9),
    inverseOnSurface = Color(0xFF1C1916),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * Перекраска любой тёмной схемы (в том числе динамической из обоев) в AMOLED:
 * фон и поверхности — чистый чёрный и глубокие тона, акценты остаются динамическими.
 */
private fun ColorScheme.amoled(): ColorScheme = copy(
    background = PureBlack,
    surface = PureBlack,
    surfaceDim = Color(0xFF060606),
    surfaceBright = Color(0xFF232323),
    surfaceContainerLowest = AmoledLowest,
    surfaceContainerLow = AmoledLow,
    surfaceContainer = AmoledContainer,
    surfaceContainerHigh = AmoledHigh,
    surfaceContainerHighest = AmoledHighest,
)

/**
 * Тема приложения: Material You — динамический цвет из обоев (API 31+) поверх
 * принудительного AMOLED-чёрного; на API < 31 — фирменная оранжевая схема.
 */
/** Масштабирование всей M3 шкалы под пользовательский «Размер текста». */
private fun Typography.scaledBy(factor: Float): Typography = Typography(
    displayLarge = displayLarge.copy(
        fontSize = (displayLarge.fontSize.value * factor).sp,
        lineHeight = (displayLarge.lineHeight.value * factor).sp
    ),
    displayMedium = displayMedium.copy(
        fontSize = (displayMedium.fontSize.value * factor).sp,
        lineHeight = (displayMedium.lineHeight.value * factor).sp
    ),
    displaySmall = displaySmall.copy(
        fontSize = (displaySmall.fontSize.value * factor).sp,
        lineHeight = (displaySmall.lineHeight.value * factor).sp
    ),
    headlineLarge = headlineLarge.copy(
        fontSize = (headlineLarge.fontSize.value * factor).sp,
        lineHeight = (headlineLarge.lineHeight.value * factor).sp
    ),
    headlineMedium = headlineMedium.copy(
        fontSize = (headlineMedium.fontSize.value * factor).sp,
        lineHeight = (headlineMedium.lineHeight.value * factor).sp
    ),
    headlineSmall = headlineSmall.copy(
        fontSize = (headlineSmall.fontSize.value * factor).sp,
        lineHeight = (headlineSmall.lineHeight.value * factor).sp
    ),
    titleLarge = titleLarge.copy(
        fontSize = (titleLarge.fontSize.value * factor).sp,
        lineHeight = (titleLarge.lineHeight.value * factor).sp
    ),
    titleMedium = titleMedium.copy(
        fontSize = (titleMedium.fontSize.value * factor).sp,
        lineHeight = (titleMedium.lineHeight.value * factor).sp
    ),
    titleSmall = titleSmall.copy(
        fontSize = (titleSmall.fontSize.value * factor).sp,
        lineHeight = (titleSmall.lineHeight.value * factor).sp
    ),
    bodyLarge = bodyLarge.copy(
        fontSize = (bodyLarge.fontSize.value * factor).sp,
        lineHeight = (bodyLarge.lineHeight.value * factor).sp
    ),
    bodyMedium = bodyMedium.copy(
        fontSize = (bodyMedium.fontSize.value * factor).sp,
        lineHeight = (bodyMedium.lineHeight.value * factor).sp
    ),
    bodySmall = bodySmall.copy(
        fontSize = (bodySmall.fontSize.value * factor).sp,
        lineHeight = (bodySmall.lineHeight.value * factor).sp
    ),
    labelLarge = labelLarge.copy(
        fontSize = (labelLarge.fontSize.value * factor).sp,
        lineHeight = (labelLarge.lineHeight.value * factor).sp
    ),
    labelMedium = labelMedium.copy(
        fontSize = (labelMedium.fontSize.value * factor).sp,
        lineHeight = (labelMedium.lineHeight.value * factor).sp
    ),
    labelSmall = labelSmall.copy(
        fontSize = (labelSmall.fontSize.value * factor).sp,
        lineHeight = (labelSmall.lineHeight.value * factor).sp
    ),
)

/** Контекст использования картинки — от него зависит, какой вариант URL брать. */
enum class ImageTier { ROW, CARD, HERO }

/** Текущее качество изображений ("low"/"medium"/"high") — задаётся в SocalineTheme. */
val LocalImageQuality = staticCompositionLocalOf { "medium" }

/** Вариант размера картинки SC для качества из настроек и контекста использования. */
fun imageVariant(quality: String, tier: ImageTier): String {
    val q = if (quality in SettingsRepository.IMAGE_QUALITIES) quality else "medium"
    return when (tier) {
        ImageTier.ROW -> when (q) {
            "low" -> "t67x67"
            "high" -> "t500x500"
            else -> "t120x120"
        }
        ImageTier.CARD -> when (q) {
            "low" -> "t120x120"
            "high" -> "t500x500"
            else -> "t200x200"
        }
        ImageTier.HERO -> when (q) {
            "low" -> "t200x200"
            else -> "t500x500"
        }
    }
}

private val ARTWORK_SIZE_REGEX = Regex("""-(?:large|t\d+x\d+)\.""")

/** Подменяет любой вариант размера обложки SoundCloud (-large, -t500x500 и т.д.) под выбранное качество. */
fun String.withImageQuality(quality: String, tier: ImageTier): String =
    replace(ARTWORK_SIZE_REGEX, "-${imageVariant(quality, tier)}.")

/**
 * Тема приложения. [imageQualityOverride] прилетает из MainActivity,
 * чтобы тумблер в настройках применялся мгновенно (без перезапуска); null — читать из prefs.
 */
@Composable
fun SocalineTheme(
    fontScale: Float = 1f,
    imageQualityOverride: String? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        SocalineDarkColors
    }
    val colorScheme = remember(base) { base.amoled() }
    val prefs = remember { SettingsRepository(context) }
    val rememberedImageQuality = remember { prefs.imageQuality }
    val imageQuality = imageQualityOverride ?: rememberedImageQuality
    val glassStyle = remember(colorScheme) {
        GlassStyle(
            tint = colorScheme.surfaceContainerHighest.copy(alpha = 0.82f),
            highlight = Color.White.copy(alpha = 0.28f),
        )
    }
    val scaledTypography = remember(fontScale) { SocalineTypography.scaledBy(fontScale) }
    CompositionLocalProvider(
        LocalGlassStyle provides glassStyle,
        LocalImageQuality provides imageQuality,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = scaledTypography,
            shapes = SocalineShapes,
            content = content,
        )
    }
}
