package com.qingyuan.lslife.admin.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 仅在 Theme 定义层集中声明 M3 语义配色方案；所有 UI 屏幕严禁硬编码颜色，统一取用 MaterialTheme.colorScheme
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1557B0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF001C47),
    secondary = Color(0xFF0E7A4E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4F4E4),
    onSecondaryContainer = Color(0xFF002113),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF0D5),
    onTertiaryContainer = Color(0xFF3A1800),
    error = Color(0xFFC5221F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE8E7),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF0F3F8),
    onBackground = Color(0xFF151922),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151922),
    surfaceVariant = Color(0xFFE6ECF5),
    onSurfaceVariant = Color(0xFF4E586B),
    outline = Color(0xFFC7D0DF),
    outlineVariant = Color(0xFFDCE3EE),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF00306E),
    primaryContainer = Color(0xFF0B4291),
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = Color(0xFF7ADBA9),
    onSecondary = Color(0xFF003822),
    secondaryContainer = Color(0xFF065B39),
    onSecondaryContainer = Color(0xFFD4F4E4),
    tertiary = Color(0xFFFFCA7B),
    onTertiary = Color(0xFF4E2600),
    tertiaryContainer = Color(0xFF6E3800),
    onTertiaryContainer = Color(0xFFFEF0D5),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1218),
    onBackground = Color(0xFFE4E8F0),
    surface = Color(0xFF181C25),
    onSurface = Color(0xFFE4E8F0),
    surfaceVariant = Color(0xFF232936),
    onSurfaceVariant = Color(0xFFB0BACB),
    outline = Color(0xFF3D4557),
    outlineVariant = Color(0xFF2A3140),
)

@Composable
fun QYAdminTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}
