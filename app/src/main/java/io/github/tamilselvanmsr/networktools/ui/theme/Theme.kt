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

/**
 * A quiet background with writing of the same hue, for labels that stand for a kind of thing. The writing has a contrast of at
 * least 6.5 to 1 against its background in both themes, and the words always say what the colour does.
 */
enum class Tint(private val light: Pair<Long, Long>, private val dark: Pair<Long, Long>) {
    BLUE(0xFFE2EEFF to 0xFF024E9A, 0xFF173254 to 0xFFB8D7FE),
    GREEN(0xFFD6F7DC to 0xFF016129, 0xFF113B1D to 0xFFA4E7B2),
    VIOLET(0xFFF0E9FF to 0xFF5D3890, 0xFF372850 to 0xFFDBCAFE),
    ORANGE(0xFFFEE8D8 to 0xFF783F02, 0xFF4B2705 to 0xFFFFC79E),
    PINK(0xFFFFE4F2 to 0xFF812661, 0xFF4A213A to 0xFFFEBEE1),
    TEAL(0xFFC7F8F7 to 0xFF055C5C, 0xFF033A3A to 0xFF7DE9E8),
    RED(0xFFFEE7E4 to 0xFF8D2425, 0xFF4F211F to 0xFFFEC4BE),
    OLIVE(0xFFF1EFC9 to 0xFF575203, 0xFF373301 to 0xFFDED88A),
    INDIGO(0xFFE7ECFF to 0xFF3C449B, 0xFF282E55 to 0xFFC8D2FE),
    LIME(0xFFE3F4D0 to 0xFF3E5A01, 0xFF27380C to 0xFFC1E19A),
    YELLOW(0xFFFCEBC7 to 0xFF664B00, 0xFF402E01 to 0xFFF3D086),
    SLATE(0xFFE7EEF5 to 0xFF48515B, 0xFF2C3239 to 0xFFCBD6E1),
    ;

    val background: Color
        @Composable get() = Color(if (LocalDark.current) dark.first else light.first)
    val content: Color
        @Composable get() = Color(if (LocalDark.current) dark.second else light.second)
}

private val LocalDark = staticCompositionLocalOf { false }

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
    CompositionLocalProvider(LocalSignals provides if (dark) darkSignals else lightSignals, LocalDark provides dark) {
        MaterialTheme(
            colorScheme = if (dark) darkColors else lightColors,
            typography = typography,
            shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
            content = content,
        )
    }
}
