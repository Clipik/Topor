package app.topor.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 60 / 30 / 10: background, grey surfaces, one accent. */
object ToporColors {
    val bg = Color(0xFF0E0E0E)
    val surface = Color(0xFF1C1C1E)
    val surfaceHigh = Color(0xFF2C2C2E)
    val text = Color(0xFFF2F2F2)
    val textDim = Color(0xFF8E8E93)
    val accent = Color(0xFFFF9F0A)

    /** Only for "done" marks, such as a saved field. */
    val ok = Color(0xFF30D158)
}

private val scheme = darkColorScheme(
    primary = ToporColors.accent,
    onPrimary = ToporColors.bg,
    secondary = ToporColors.accent,
    onSecondary = ToporColors.bg,
    background = ToporColors.bg,
    onBackground = ToporColors.text,
    surface = ToporColors.surface,
    onSurface = ToporColors.text,
    surfaceVariant = ToporColors.surfaceHigh,
    onSurfaceVariant = ToporColors.textDim,
    surfaceContainer = ToporColors.surface,
    surfaceContainerHigh = ToporColors.surfaceHigh,
    surfaceContainerHighest = ToporColors.surfaceHigh,
    surfaceContainerLow = ToporColors.surface,
    outline = ToporColors.surfaceHigh,
    outlineVariant = ToporColors.surfaceHigh,
    error = ToporColors.accent,
    onError = ToporColors.bg,
)

@Composable
fun ToporTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
