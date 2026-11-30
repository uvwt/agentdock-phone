package com.uvwt.agentdock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object AgentDockSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF006BC7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7EAFF),
    onPrimaryContainer = Color(0xFF001C37),
    secondary = Color(0xFF48627B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD4E5FA),
    onSecondaryContainer = Color(0xFF041E30),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFFCFCFF),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFE0E6ED),
    onSurfaceVariant = Color(0xFF41474E),
    outline = Color(0xFF71777F),
    outlineVariant = Color(0xFFC1C7CF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CCBFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497E),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFFB7C9E0),
    onSecondary = Color(0xFF213246),
    secondaryContainer = Color(0xFF38485C),
    onSecondaryContainer = Color(0xFFD3E5F9),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE0E3E8),
    surface = Color(0xFF111418),
    onSurface = Color(0xFFE0E3E8),
    surfaceVariant = Color(0xFF41474E),
    onSurfaceVariant = Color(0xFFC1C7CF),
    outline = Color(0xFF8B9199),
    outlineVariant = Color(0xFF41474E),
)

private val AgentDockShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val AgentDockTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = titleMedium.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        bodyLarge = bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 22.sp,
        ),
        bodyMedium = bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        bodySmall = bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 18.sp,
        ),
        labelLarge = labelLarge.copy(
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelMedium = labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

@Composable
internal fun AgentDockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AgentDockTypography,
        shapes = AgentDockShapes,
        content = content,
    )
}
