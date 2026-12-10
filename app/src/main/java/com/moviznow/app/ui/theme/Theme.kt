package com.moviznow.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = Emerald500,
    onPrimary = PureBlack,
    primaryContainer = Emerald700,
    onPrimaryContainer = PureWhite,
    secondary = VipGold,
    onSecondary = PureBlack,
    background = ObsidianBg,
    onBackground = Slate50,
    surface = ObsidianSurface,
    onSurface = Slate50,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = Slate400,
    surfaceTint = Color.Transparent,
    outline = ObsidianBorder
)

private val LightColorScheme = lightColorScheme(
    primary = Emerald600,
    onPrimary = PureWhite,
    primaryContainer = Emerald500,
    onPrimaryContainer = PureBlack,
    secondary = Emerald600,
    onSecondary = PureWhite,
    background = PorcelainBg,
    onBackground = Zinc950,
    surface = PureWhite,
    onSurface = Zinc950,
    surfaceVariant = Zinc100,
    onSurfaceVariant = Zinc600,
    surfaceTint = Color.Transparent,
    outline = Zinc200
)

private val CrispPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)
private val CrispLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

val CrispCompactTextStyle = TextStyle(
    platformStyle = CrispPlatformTextStyle,
    lineHeightStyle = CrispLineHeightStyle
)

val CrispNumericTextStyle = TextStyle(
    platformStyle = CrispPlatformTextStyle,
    lineHeightStyle = CrispLineHeightStyle,
    fontFeatureSettings = "tnum"
)

private fun TextStyle.crisp(
    tracking: TextUnit,
    lineHeightOverride: TextUnit = lineHeight
): TextStyle = copy(
    platformStyle = CrispPlatformTextStyle,
    lineHeightStyle = CrispLineHeightStyle,
    letterSpacing = tracking,
    lineHeight = lineHeightOverride
)

private val BaseM3Typography = Typography()

val MovizNowTypography = Typography(
    displayLarge = BaseM3Typography.displayLarge.crisp((-0.5).sp),
    displayMedium = BaseM3Typography.displayMedium.crisp((-0.3).sp),
    displaySmall = BaseM3Typography.displaySmall.crisp((-0.2).sp),
    headlineLarge = BaseM3Typography.headlineLarge.crisp((-0.3).sp),
    headlineMedium = BaseM3Typography.headlineMedium.crisp((-0.2).sp),
    headlineSmall = BaseM3Typography.headlineSmall.crisp((-0.15).sp),
    titleLarge = BaseM3Typography.titleLarge.crisp((-0.2).sp),
    titleMedium = BaseM3Typography.titleMedium.crisp((-0.15).sp),
    titleSmall = BaseM3Typography.titleSmall.crisp((-0.05).sp),
    bodyLarge = BaseM3Typography.bodyLarge.crisp(0.sp, lineHeightOverride = TextUnit.Unspecified),
    bodyMedium = BaseM3Typography.bodyMedium.crisp(0.sp),
    bodySmall = BaseM3Typography.bodySmall.crisp(0.sp),
    labelLarge = BaseM3Typography.labelLarge.crisp(0.05.sp),
    labelMedium = BaseM3Typography.labelMedium.crisp(0.1.sp),
    labelSmall = BaseM3Typography.labelSmall.crisp(0.1.sp)
)

@Composable
fun MovizNowTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(darkTheme, colorScheme) {
            val activity = view.context as? Activity ?: return@LaunchedEffect
            val window = activity.window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MovizNowTypography,
        content = content
    )
}
