package io.github.tamilselvanmsr.networktools.ui.theme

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours with a fixed meaning. The series hues were chosen as a set that stays distinct with colour blindness. */
@Immutable
data class Signals(
    val series1: Color,
    val series2: Color,
    val series3: Color,
    val muted: Color,
    val good: Color,
    val warning: Color,
    val serious: Color,
    val critical: Color,
    val hairline: Color,
)

private val lightSignals = Signals(
    series1 = Color(0xFF257DE0), series2 = Color(0xFFF47230), series3 = Color(0xFF00B894), muted = Color(0xFFA9B2BD),
    good = Color(0xFF0AAC23), warning = Color(0xFFFBB315), serious = Color(0xFFF18A59), critical = Color(0xFFDC3C3D), hairline = Color(0xFFDDE2E9),
)

private val darkSignals = Signals(
    series1 = Color(0xFF338CED), series2 = Color(0xFFE76624), series3 = Color(0xFF00A888), muted = Color(0xFF5C646E),
    good = Color(0xFF0AAC23), warning = Color(0xFFFBB315), serious = Color(0xFFF18A59), critical = Color(0xFFDC3C3D), hairline = Color(0xFF2F3338),
)

private val lightColors = lightColorScheme(
    primary = Color(0xFF1757AC), onPrimary = Color.White, primaryContainer = Color(0xFFDCE9FB), onPrimaryContainer = Color(0xFF0E3D7E),
    secondary = Color(0xFF4A5563), onSecondary = Color.White, secondaryContainer = Color(0xFFDCE9FB), onSecondaryContainer = Color(0xFF0E3D7E),
    tertiary = Color(0xFF006C10), onTertiary = Color.White,
    background = Color(0xFFF3F5F8), onBackground = Color(0xFF14181F), surface = Color(0xFFF3F5F8), onSurface = Color(0xFF14181F),
    surfaceVariant = Color(0xFFE6EAF0), onSurfaceVariant = Color(0xFF56606D), outline = Color(0xFF8A94A1), outlineVariant = Color(0xFFD3D9E1),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEDF0F5), surfaceContainerHighest = Color(0xFFE6EAF0),
    error = Color(0xFFB92526), onError = Color.White, errorContainer = Color(0xFFFCE3E3), onErrorContainer = Color(0xFF7A1415),
)

private val darkColors = darkColorScheme(
    primary = Color(0xFF6AABF1), onPrimary = Color(0xFF06264D), primaryContainer = Color(0xFF17375F), onPrimaryContainer = Color(0xFFCCE3FD),
    secondary = Color(0xFFB4BDC8), onSecondary = Color(0xFF1C2228), secondaryContainer = Color(0xFF17375F), onSecondaryContainer = Color(0xFFCCE3FD),
    tertiary = Color(0xFF6CD67A), onTertiary = Color(0xFF00390A),
    background = Color(0xFF0E1013), onBackground = Color(0xFFECEEF1), surface = Color(0xFF0E1013), onSurface = Color(0xFFECEEF1),
    surfaceVariant = Color(0xFF282C31), onSurfaceVariant = Color(0xFFA3ABB5), outline = Color(0xFF727A84), outlineVariant = Color(0xFF363B41),
    surfaceContainerLowest = Color(0xFF0A0C0E), surfaceContainerLow = Color(0xFF191B1E), surfaceContainer = Color(0xFF191B1E), surfaceContainerHigh = Color(0xFF22252A), surfaceContainerHighest = Color(0xFF282C31),
    error = Color(0xFFF08A8A), onError = Color(0xFF4A0A0B), errorContainer = Color(0xFF4A1819), onErrorContainer = Color(0xFFFCDADA),
)

private val LocalSignals = staticCompositionLocalOf { lightSignals }

private val base = Typography()
private const val TABULAR = "tnum"

private val typography = Typography(
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp, fontFeatureSettings = TABULAR),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, fontFeatureSettings = TABULAR),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(letterSpacing = 0.1.sp, fontFeatureSettings = TABULAR),
    bodySmall = base.bodySmall.copy(letterSpacing = 0.1.sp, fontFeatureSettings = TABULAR),
    labelLarge = base.labelLarge.copy(letterSpacing = 0.sp),
)

object AppTheme {
    val signals: Signals
        @Composable get() = LocalSignals.current

    /** Addresses line up and similar characters stay apart in a fixed-width face. */
    val mono: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 0.sp)
}

@Composable
fun NetworkToolsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSignals provides if (dark) darkSignals else lightSignals) {
        MaterialTheme(
            colorScheme = if (dark) darkColors else lightColors,
            typography = typography,
            shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
            content = content,
        )
    }
}
