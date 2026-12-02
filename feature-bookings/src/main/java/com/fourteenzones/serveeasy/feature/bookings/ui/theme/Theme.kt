package com.fourteenzones.serveeasy.feature.bookings.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus

private val BrandPrimaryLight = Color(0xFF0F6B5E)
private val BrandOnPrimaryLight = Color(0xFFFFFFFF)
private val BrandPrimaryContainerLight = Color(0xFFA6F2E2)
private val BrandSecondaryLight = Color(0xFF3E6373)
private val BrandTertiaryLight = Color(0xFFD97706)
private val BrandBackgroundLight = Color(0xFFF6FAF8)
private val BrandSurfaceLight = Color(0xFFFFFFFF)

private val BrandPrimaryDark = Color(0xFF8AD6C6)
private val BrandOnPrimaryDark = Color(0xFF003730)
private val BrandPrimaryContainerDark = Color(0xFF005046)
private val BrandSecondaryDark = Color(0xFFA6CCDF)
private val BrandTertiaryDark = Color(0xFFFBBF24)
private val BrandBackgroundDark = Color(0xFF0E1513)
private val BrandSurfaceDark = Color(0xFF161E1C)

private val LightColors: ColorScheme =
    lightColorScheme(
        primary = BrandPrimaryLight,
        onPrimary = BrandOnPrimaryLight,
        primaryContainer = BrandPrimaryContainerLight,
        secondary = BrandSecondaryLight,
        tertiary = BrandTertiaryLight,
        background = BrandBackgroundLight,
        surface = BrandSurfaceLight,
    )

private val DarkColors: ColorScheme =
    darkColorScheme(
        primary = BrandPrimaryDark,
        onPrimary = BrandOnPrimaryDark,
        primaryContainer = BrandPrimaryContainerDark,
        secondary = BrandSecondaryDark,
        tertiary = BrandTertiaryDark,
        background = BrandBackgroundDark,
        surface = BrandSurfaceDark,
    )

@Composable
fun ServeEasyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}

/**
 * Consistent status colors across Dashboard cards, Booking badges, and Google Map markers.
 */
fun BookingStatus.statusColor(): Color =
    when (this) {
        BookingStatus.PENDING -> Color(0xFFD97706) // Amber
        BookingStatus.CONFIRMED -> Color(0xFF2563EB) // Royal Blue
        BookingStatus.IN_PROGRESS -> Color(0xFF0F766E) // Deep Teal
        BookingStatus.COMPLETED -> Color(0xFF16A34A) // Emerald Green
        BookingStatus.CANCELLED -> Color(0xFFDC2626) // Crimson Red
    }
