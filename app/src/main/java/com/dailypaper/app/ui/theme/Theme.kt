package com.dailypaper.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B4965),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD0E4F5),
    onPrimaryContainer = Color(0xFF0A2233),
    secondary = Color(0xFF3D7A6E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8EDE4),
    onSecondaryContainer = Color(0xFF0E3029),
    tertiary = Color(0xFF6B4E71),
    tertiaryContainer = Color(0xFFF3DCF8),
    background = Color(0xFFF9FAF7),
    surface = Color(0xFFF9FAF7),
    surfaceVariant = Color(0xFFE7EAE4)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9AC9EB),
    onPrimary = Color(0xFF072B40),
    primaryContainer = Color(0xFF163D57),
    onPrimaryContainer = Color(0xFFD0E4F5),
    secondary = Color(0xFF8BD1C2),
    onSecondary = Color(0xFF0D382F),
    secondaryContainer = Color(0xFF235248),
    onSecondaryContainer = Color(0xFFC8EDE4),
    tertiary = Color(0xFFD8B9DF),
    tertiaryContainer = Color(0xFF513857),
    background = Color(0xFF111417),
    surface = Color(0xFF111417),
    surfaceVariant = Color(0xFF282D33)
)

private val ExpressiveShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val ExpressiveTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    )
)

@Composable
fun RePalingoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content
    )
}
