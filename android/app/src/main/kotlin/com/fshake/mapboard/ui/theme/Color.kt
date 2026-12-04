package com.fshake.mapboard.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// 浅色板原始色值。十六进制只允许出现在本文件，其他文件一律引用 scheme 或 MbPalette。
internal val MbLightPrimary = Color(0xFF1D8348)
internal val MbLightOnPrimary = Color(0xFFFFFFFF)
internal val MbLightPrimaryContainer = Color(0xFFB7F0CC)
internal val MbLightOnPrimaryContainer = Color(0xFF00210F)
internal val MbLightSecondary = Color(0xFF4E6355)
internal val MbLightSecondaryContainer = Color(0xFFD0E8D9)
internal val MbLightBackground = Color(0xFFF6FBF6)
internal val MbLightOnBackground = Color(0xFF171D19)
internal val MbLightSurface = Color(0xFFF6FBF6)
internal val MbLightOnSurface = Color(0xFF171D19)
internal val MbLightSurfaceVariant = Color(0xFFDDE5DC)
internal val MbLightSurfaceContainerLowest = Color(0xFFFFFFFF)
internal val MbLightSurfaceContainerLow = Color(0xFFF0F5F0)
internal val MbLightSurfaceContainer = Color(0xFFEAEFEA)
internal val MbLightSurfaceContainerHigh = Color(0xFFE4EAE5)
internal val MbLightSurfaceContainerHighest = Color(0xFFDFE4DF)
internal val MbLightOnSurfaceVariant = Color(0xFF414942)
internal val MbLightOutline = Color(0xFF717971)
internal val MbLightError = Color(0xFFBA1A1A)
internal val MbLightOnError = Color(0xFFFFFFFF)

// 深色板原始色值。深色主色提亮到 #7FDBA2，保证在深底上可读。
internal val MbDarkPrimary = Color(0xFF7FDBA2)
internal val MbDarkOnPrimary = Color(0xFF003920)
internal val MbDarkPrimaryContainer = Color(0xFF00522F)
internal val MbDarkOnPrimaryContainer = Color(0xFF9CF8BC)
internal val MbDarkSecondary = Color(0xFFB5CCBB)
internal val MbDarkSecondaryContainer = Color(0xFF374B3E)
internal val MbDarkBackground = Color(0xFF0F1511)
internal val MbDarkOnBackground = Color(0xFFDFE4DD)
internal val MbDarkSurface = Color(0xFF0F1511)
internal val MbDarkOnSurface = Color(0xFFDFE4DD)
internal val MbDarkSurfaceVariant = Color(0xFF414942)
internal val MbDarkSurfaceContainerLowest = Color(0xFF0A0F0C)
internal val MbDarkSurfaceContainerLow = Color(0xFF171D19)
internal val MbDarkSurfaceContainer = Color(0xFF1B211D)
internal val MbDarkSurfaceContainerHigh = Color(0xFF252B27)
internal val MbDarkSurfaceContainerHighest = Color(0xFF303632)
internal val MbDarkOnSurfaceVariant = Color(0xFFC1C9C0)
internal val MbDarkOutline = Color(0xFF8B938A)
internal val MbDarkError = Color(0xFFFFB4AB)
internal val MbDarkOnError = Color(0xFF690005)

/** 浅色主题色板：固定墨绿，不接 dynamicColor。 */
internal val MbLightColorScheme: ColorScheme = lightColorScheme(
    primary = MbLightPrimary,
    onPrimary = MbLightOnPrimary,
    primaryContainer = MbLightPrimaryContainer,
    onPrimaryContainer = MbLightOnPrimaryContainer,
    secondary = MbLightSecondary,
    onSecondary = MbLightOnPrimary,
    secondaryContainer = MbLightSecondaryContainer,
    onSecondaryContainer = MbLightOnPrimaryContainer,
    background = MbLightBackground,
    onBackground = MbLightOnBackground,
    surface = MbLightSurface,
    onSurface = MbLightOnSurface,
    surfaceVariant = MbLightSurfaceVariant,
    surfaceContainerLowest = MbLightSurfaceContainerLowest,
    surfaceContainerLow = MbLightSurfaceContainerLow,
    surfaceContainer = MbLightSurfaceContainer,
    surfaceContainerHigh = MbLightSurfaceContainerHigh,
    surfaceContainerHighest = MbLightSurfaceContainerHighest,
    onSurfaceVariant = MbLightOnSurfaceVariant,
    outline = MbLightOutline,
    error = MbLightError,
    onError = MbLightOnError,
)

/** 深色主题色板：与浅色一一对应，主色仍是墨绿系。 */
internal val MbDarkColorScheme: ColorScheme = darkColorScheme(
    primary = MbDarkPrimary,
    onPrimary = MbDarkOnPrimary,
    primaryContainer = MbDarkPrimaryContainer,
    onPrimaryContainer = MbDarkOnPrimaryContainer,
    secondary = MbDarkSecondary,
    onSecondary = MbDarkOnPrimary,
    secondaryContainer = MbDarkSecondaryContainer,
    onSecondaryContainer = MbDarkOnPrimaryContainer,
    background = MbDarkBackground,
    onBackground = MbDarkOnBackground,
    surface = MbDarkSurface,
    onSurface = MbDarkOnSurface,
    surfaceVariant = MbDarkSurfaceVariant,
    surfaceContainerLowest = MbDarkSurfaceContainerLowest,
    surfaceContainerLow = MbDarkSurfaceContainerLow,
    surfaceContainer = MbDarkSurfaceContainer,
    surfaceContainerHigh = MbDarkSurfaceContainerHigh,
    surfaceContainerHighest = MbDarkSurfaceContainerHighest,
    onSurfaceVariant = MbDarkOnSurfaceVariant,
    outline = MbDarkOutline,
    error = MbDarkError,
    onError = MbDarkOnError,
)
