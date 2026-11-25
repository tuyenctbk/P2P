package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

fun parseHexColor(hexString: String, fallback: Color): Color {
    return try {
        val clean = hexString.trim().removePrefix("#")
        val colorInt = when (clean.length) {
            6 -> (0xFF000000 or clean.toLong(16)).toInt()
            8 -> clean.toLong(16).toInt()
            3 -> {
                val r = clean[0].toString().repeat(2)
                val g = clean[1].toString().repeat(2)
                val b = clean[2].toString().repeat(2)
                (0xFF000000 or "$r$g$b".toLong(16)).toInt()
            }
            else -> return fallback
        }
        Color(colorInt)
    } catch (e: Exception) {
        fallback
    }
}

private fun createDynamicColorScheme(
    accentColor: Color,
    useDarkTheme: Boolean
): ColorScheme {
    val onPrimaryColor = if (accentColor.luminance() > 0.45f) Color(0xFF090D16) else Color.White
    return if (useDarkTheme) {
        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimaryColor,
            primaryContainer = accentColor.copy(alpha = 0.22f),
            onPrimaryContainer = TextPrimaryDark,
            secondary = SecondaryCyanDark,
            onSecondary = Color(0xFF062030),
            secondaryContainer = SecondaryContainerDark,
            onSecondaryContainer = Color(0xFFBAE6FD),
            tertiary = SuccessGreen,
            onTertiary = Color(0xFF052E16),
            background = DarkBackground,
            onBackground = TextPrimaryDark,
            surface = DarkSurface,
            onSurface = TextPrimaryDark,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = TextSecondaryDark,
            outline = FrostedBorderDark,
            outlineVariant = Color(0x18FFFFFF),
            error = ErrorRed,
            onError = Color.White,
            errorContainer = Color(0xFF451219),
            onErrorContainer = Color(0xFFFECACA)
        )
    } else {
        lightColorScheme(
            primary = accentColor,
            onPrimary = onPrimaryColor,
            primaryContainer = accentColor.copy(alpha = 0.14f),
            onPrimaryContainer = Color(0xFF1E1B4B),
            secondary = SecondaryCyan,
            onSecondary = Color.White,
            secondaryContainer = SecondaryContainerLight,
            onSecondaryContainer = Color(0xFF0C4A6E),
            tertiary = SuccessGreen,
            onTertiary = Color.White,
            background = LightBackground,
            onBackground = TextPrimaryLight,
            surface = LightSurface,
            onSurface = TextPrimaryLight,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = TextSecondaryLight,
            outline = FrostedBorderLight,
            outlineVariant = Color(0x140F172A),
            error = ErrorRed,
            onError = Color.White,
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF7F1D1D)
        )
    }
}

@Composable
fun MyApplicationTheme(
    themeMode: String = "SYSTEM",
    accentColorHex: String = "#4F46E5",
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDarkTheme = when (themeMode) {
        "LIGHT" -> false
        "DARK" -> true
        else -> darkTheme
    }

    val dynamicAccent = parseHexColor(
        accentColorHex,
        if (useDarkTheme) PrimaryIndigoDark else PrimaryIndigo
    )

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        accentColorHex.isNotBlank() && accentColorHex != "#4F46E5" -> {
            createDynamicColorScheme(dynamicAccent, useDarkTheme)
        }
        useDarkTheme -> createDynamicColorScheme(PrimaryIndigoDark, true)
        else -> createDynamicColorScheme(PrimaryIndigo, false)
    }

    MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
