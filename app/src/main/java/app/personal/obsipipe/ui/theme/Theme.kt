package app.personal.obsipipe.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ObsidianColorScheme = darkColorScheme(
    primary = TealAccent,
    onPrimary = ObsidianBg,
    primaryContainer = TealAccentDark,
    onPrimaryContainer = TealAccent,
    secondary = TextSecondary,
    onSecondary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    error = DangerCoral,
    onError = ObsidianBg,
)

private val AmoledColorScheme = ObsidianColorScheme.copy(
    background = AmoledBg,
    surface = AmoledSurface,
    surfaceVariant = AmoledSurfaceHigh,
    outline = AmoledBorder,
)

@Composable
fun ObsiPipeTheme(
    amoledDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = if (amoledDark) AmoledColorScheme else ObsidianColorScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = ObsiPipeTypography,
        content = content,
    )
}
