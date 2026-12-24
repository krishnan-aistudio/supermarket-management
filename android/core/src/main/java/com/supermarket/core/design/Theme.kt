package com.supermarket.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supermarket.core.R

// The same colours as the website, in web/customer/src/styles.css.
// Beetroot for actions, marigold for offers, leaf for "in stock". Each colour has one job.

private val Light = lightColorScheme(
    primary = Color(0xFF7A1F4B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF9E9F1),
    onPrimaryContainer = Color(0xFF7A1F4B),
    secondaryContainer = Color(0xFFF9E9F1),
    onSecondaryContainer = Color(0xFF7A1F4B),
    background = Color.White,
    onBackground = Color(0xFF2A1220),
    surface = Color.White,
    onSurface = Color(0xFF2A1220),
    surfaceVariant = Color(0xFFF6F2F5),
    onSurfaceVariant = Color(0xFF6D5A66),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF6F2F5),
    surfaceContainerHighest = Color(0xFFF6F2F5),
    outline = Color(0xFF9A8793),
    outlineVariant = Color(0xFFE6DDE3),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEB),
    onErrorContainer = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF191BD),
    onPrimary = Color(0xFF3B1027),
    primaryContainer = Color(0xFF3C1A2B),
    onPrimaryContainer = Color(0xFFF191BD),
    secondaryContainer = Color(0xFF3C1A2B),
    onSecondaryContainer = Color(0xFFF191BD),
    background = Color(0xFF170D13),
    onBackground = Color(0xFFF7EEF3),
    surface = Color(0xFF170D13),
    onSurface = Color(0xFFF7EEF3),
    surfaceVariant = Color(0xFF241720),
    onSurfaceVariant = Color(0xFFB9A5B0),
    surfaceContainerLowest = Color(0xFF170D13),
    surfaceContainerLow = Color(0xFF170D13),
    surfaceContainer = Color(0xFF170D13),
    surfaceContainerHigh = Color(0xFF241720),
    surfaceContainerHighest = Color(0xFF241720),
    outline = Color(0xFF85707C),
    outlineVariant = Color(0xFF3B2934),
    error = Color(0xFFFF9C92),
    onError = Color(0xFF43191A),
    errorContainer = Color(0xFF43191A),
    onErrorContainer = Color(0xFFFF9C92),
)

/** Colours that Material has no place for. */
@Immutable
data class ShopColors(val action: Color, val onAction: Color, val offer: Color, val onOffer: Color, val inStock: Color)

private val LightShop = ShopColors(Color(0xFF7A1F4B), Color.White, Color(0xFFFFB627), Color(0xFF3B1027), Color(0xFF1A7049))
private val DarkShop = ShopColors(Color(0xFFA52F68), Color.White, Color(0xFFFFB627), Color(0xFF3B1027), Color(0xFF6FD1A1))
private val LocalShopColors = staticCompositionLocalOf { LightShop }

val MaterialTheme.shopColors: ShopColors
    @Composable get() = LocalShopColors.current

private val Anek = FontFamily(
    Font(R.font.anek_latin_regular, FontWeight.Normal),
    Font(R.font.anek_latin_medium, FontWeight.Medium),
    Font(R.font.anek_latin_semibold, FontWeight.SemiBold),
    Font(R.font.anek_latin_bold, FontWeight.Bold),
)
private val AnekNarrow = FontFamily(Font(R.font.anek_latin_narrow_bold, FontWeight.Bold))

private fun heading(size: Int, line: Int) =
    TextStyle(fontFamily = AnekNarrow, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (-0.1).sp)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Anek, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val Type = Typography(
    headlineLarge = heading(32, 36),
    headlineMedium = heading(28, 32),
    headlineSmall = heading(24, 28),
    titleLarge = heading(21, 26),
    titleMedium = text(17, 22, FontWeight.SemiBold),
    titleSmall = text(15, 20, FontWeight.SemiBold),
    bodyLarge = text(17, 25),
    bodyMedium = text(15, 21),
    bodySmall = text(14, 19),
    labelLarge = text(16, 20, FontWeight.SemiBold),
    labelMedium = text(13, 17, FontWeight.Medium),
    labelSmall = text(12, 16, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun SupermarketTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalShopColors provides if (dark) DarkShop else LightShop) {
        MaterialTheme(if (dark) Dark else Light, Corners, Type, content)
    }
}
