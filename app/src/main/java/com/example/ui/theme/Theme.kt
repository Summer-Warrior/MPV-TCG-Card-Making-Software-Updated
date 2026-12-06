package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioGold,
    onPrimary = OnStudioGold,
    primaryContainer = StudioGoldContainer,
    onPrimaryContainer = OnStudioGoldContainer,
    secondary = SlateAccent,
    onSecondary = OnSlateAccent,
    secondaryContainer = SlateAccentContainer,
    onSecondaryContainer = OnSlateAccentContainer,
    tertiary = StatusConnected,
    onTertiary = OnStatusConnected,
    tertiaryContainer = StatusConnectedContainer,
    onTertiaryContainer = OnStatusConnectedContainer,
    error = StudioError,
    onError = OnStudioError,
    errorContainer = StudioErrorContainer,
    onErrorContainer = OnStudioErrorContainer,
    background = GraphiteBg,
    onBackground = StudioTextPrimary,
    surface = GraphiteSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = GraphiteSurfaceHigh,
    onSurfaceVariant = StudioTextMuted,
    surfaceContainerLowest = MseDarkCanvasMat,
    surfaceContainerLow = GraphiteSurface,
    surfaceContainer = GraphiteSurfaceHigh,
    surfaceContainerHigh = GraphiteSurfaceHighest,
    surfaceContainerHighest = GraphiteSurfaceHighest,
    outline = GraphiteOutline,
    outlineVariant = GraphiteOutlineSubtle,
)

private val StudioLightColorScheme = lightColorScheme(
    primary = MseLightSteelBlue,
    onPrimary = OnLightGold,
    primaryContainer = MseLightSteelContainer,
    onPrimaryContainer = MseLightOnSteelContainer,
    secondary = LightGold,
    onSecondary = OnLightGold,
    secondaryContainer = LightGoldContainer,
    onSecondaryContainer = OnLightGoldContainer,
    tertiary = LightConnected,
    onTertiary = OnLightGold,
    tertiaryContainer = LightConnectedContainer,
    onTertiaryContainer = OnStatusConnected,
    error = LightError,
    onError = OnLightGold,
    errorContainer = LightErrorContainer,
    onErrorContainer = OnStudioError,
    background = MseLightChrome,
    onBackground = LightTextPrimary,
    surface = MseLightPanel,
    onSurface = LightTextPrimary,
    surfaceVariant = MseLightHeader,
    onSurfaceVariant = LightTextMuted,
    surfaceContainerLowest = MseLightCanvasMat,
    surfaceContainerLow = MseLightZebra,
    surfaceContainer = MseLightChrome,
    surfaceContainerHigh = MseLightHeader,
    surfaceContainerHighest = MseLightCanvasMat,
    outline = MseLightBevelBorder,
    outlineVariant = MseLightSubtleBorder,
)

enum class WorkspaceVisualTheme {
    MSE_DESIGNER,
    DATA_EDITOR_X_CODER,
}

private val DataEditorXDarkColorScheme = darkColorScheme(
    primary = DexCyan,
    onPrimary = OnDexCyan,
    primaryContainer = DexCyanContainer,
    onPrimaryContainer = OnDexCyanContainer,
    secondary = DexSteelSecondary,
    onSecondary = OnDexSteel,
    secondaryContainer = DexSteelContainer,
    onSecondaryContainer = OnDexSteelContainer,
    tertiary = StatusConnected,
    onTertiary = OnStatusConnected,
    tertiaryContainer = StatusConnectedContainer,
    onTertiaryContainer = OnStatusConnectedContainer,
    error = StudioError,
    onError = OnStudioError,
    errorContainer = StudioErrorContainer,
    onErrorContainer = OnStudioErrorContainer,
    background = DexDarkBg,
    onBackground = DexTextPrimary,
    surface = DexDarkSurface,
    onSurface = DexTextPrimary,
    surfaceVariant = DexDarkSurfaceHigh,
    onSurfaceVariant = DexTextMuted,
    surfaceContainerLowest = DexDarkCodeBg,
    surfaceContainerLow = DexDarkSurface,
    surfaceContainer = DexDarkSurfaceHigh,
    surfaceContainerHigh = DexDarkSurfaceHighest,
    surfaceContainerHighest = DexDarkSurfaceHighest,
    outline = DexDarkOutline,
    outlineVariant = DexDarkOutlineSubtle,
)

private val DataEditorXLightColorScheme = lightColorScheme(
    primary = DexLightCyan,
    onPrimary = OnDexLightCyan,
    primaryContainer = DexLightCyanContainer,
    onPrimaryContainer = OnDexLightCyanContainer,
    secondary = DexLightSteel,
    onSecondary = OnDexLightSteel,
    secondaryContainer = DexLightSteelContainer,
    onSecondaryContainer = OnDexLightSteelContainer,
    tertiary = LightConnected,
    onTertiary = OnDexLightCyan,
    tertiaryContainer = LightConnectedContainer,
    onTertiaryContainer = OnStatusConnected,
    error = LightError,
    onError = OnDexLightCyan,
    errorContainer = LightErrorContainer,
    onErrorContainer = OnStudioError,
    background = DexLightBg,
    onBackground = LightTextPrimary,
    surface = DexLightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = DexLightSurfaceHigh,
    onSurfaceVariant = LightTextMuted,
    surfaceContainerLowest = DexLightSurface,
    surfaceContainerLow = DexLightBg,
    surfaceContainer = DexLightSurfaceHigh,
    surfaceContainerHigh = DexLightSurfaceHighest,
    surfaceContainerHighest = DexLightSurfaceHighest,
    outline = DexLightOutline,
    outlineVariant = DexLightSurfaceHighest,
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

val MseDesktopShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun TcgStudioTheme(
    darkTheme: Boolean = true,
    workspaceTheme: WorkspaceVisualTheme = WorkspaceVisualTheme.MSE_DESIGNER,
    content: @Composable () -> Unit,
) {
    val colorScheme = when (workspaceTheme) {
        WorkspaceVisualTheme.MSE_DESIGNER -> if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
        WorkspaceVisualTheme.DATA_EDITOR_X_CODER -> if (darkTheme) DataEditorXDarkColorScheme else DataEditorXLightColorScheme
    }
    val shapes = when (workspaceTheme) {
        WorkspaceVisualTheme.MSE_DESIGNER -> MseDesktopShapes
        WorkspaceVisualTheme.DATA_EDITOR_X_CODER -> StudioShapes
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = shapes,
        content = content,
    )
}
