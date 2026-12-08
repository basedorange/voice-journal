package app.voicejournal.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.voicejournal.R
import app.voicejournal.data.DarkMode
import app.voicejournal.data.ThemeChoice

/**
 * One colour palette. Light mode is "Paper & tide": warm paper with ink headings.
 * Dark mode is "Night tide": a deep wash of the ink colour with a glowing accent.
 */
data class Palette(
    val ink: Color,        // headings, primary buttons (light mode)
    val inkLight: Color,   // primary in dark mode
    val accent: Color,     // the Record button and highlights
    val accentDeep: Color, // accent text on paper
    val accentSoft: Color, // soft accent fills
    val night: Color,      // darkest background in dark mode
)

val TealCoral = Palette(
    ink = Color(0xFF0F4C5C), inkLight = Color(0xFF7FC4C9),
    accent = Color(0xFFF08A5D), accentDeep = Color(0xFFC2553A), accentSoft = Color(0xFFFFD3B8),
    night = Color(0xFF061A20),
)
val CoralTeal = Palette(
    ink = Color(0xFFA94A33), inkLight = Color(0xFFF5A982),
    accent = Color(0xFF2E8A94), accentDeep = Color(0xFF1F6670), accentSoft = Color(0xFFBFE3E3),
    night = Color(0xFF1E1210),
)
val SageSand = Palette(
    ink = Color(0xFF3F5E4B), inkLight = Color(0xFFA7C8B0),
    accent = Color(0xFFD9A05B), accentDeep = Color(0xFF9E6B2C), accentSoft = Color(0xFFF1DDB8),
    night = Color(0xFF111C15),
)
val DuskRose = Palette(
    ink = Color(0xFF4B3F72), inkLight = Color(0xFFBCB1E3),
    accent = Color(0xFFE38E8E), accentDeep = Color(0xFFB25863), accentSoft = Color(0xFFF7D2CF),
    night = Color(0xFF15112A),
)

fun ThemeChoice.palette(): Palette? = when (this) {
    ThemeChoice.TEAL_CORAL -> TealCoral
    ThemeChoice.CORAL_TEAL -> CoralTeal
    ThemeChoice.SAGE_SAND -> SageSand
    ThemeChoice.DUSK_ROSE -> DuskRose
    ThemeChoice.WALLPAPER -> null
}

// Warm paper tones shared by every light palette.
private val Paper = Color(0xFFF6F1EA)
private val PaperCard = Color(0xFFFFFDF9)
private val PaperInk = Color(0xFF1F2D30)
private val PaperMuted = Color(0xFF6E7C7A)

private fun lightScheme(p: Palette) = lightColorScheme(
    primary = p.ink, onPrimary = Paper,
    primaryContainer = lerp(p.ink, Paper, 0.82f), onPrimaryContainer = p.ink,
    secondary = p.accentDeep, onSecondary = Color.White,
    secondaryContainer = p.accentSoft, onSecondaryContainer = lerp(p.accentDeep, Color.Black, 0.45f),
    tertiary = p.accent, onTertiary = Color.White,
    tertiaryContainer = p.accentSoft, onTertiaryContainer = lerp(p.accentDeep, Color.Black, 0.45f),
    background = Paper, onBackground = PaperInk,
    surface = Paper, onSurface = PaperInk,
    surfaceVariant = Color(0xFFEDE6DC), onSurfaceVariant = PaperMuted,
    surfaceBright = Color(0xFFFAF7F2), surfaceDim = Color(0xFFE8E0D4),
    surfaceContainerLowest = PaperCard,
    surfaceContainerLow = Color(0xFFF3ECE3),
    surfaceContainer = Color(0xFFEDE6DC),
    surfaceContainerHigh = Color(0xFFF2ECE4),
    surfaceContainerHighest = Color(0xFFE6DED2),
    outline = Color(0xFFB9AFA2), outlineVariant = Color(0xFFE2D9CC),
    inverseSurface = p.ink, inverseOnSurface = Paper, inversePrimary = p.inkLight,
    error = Color(0xFFB3261E),
)

private fun darkScheme(p: Palette): ColorScheme {
    fun wash(t: Float) = lerp(p.night, p.ink, t)
    val text = Color(0xFFE8F1EF)
    return darkColorScheme(
        primary = p.inkLight, onPrimary = p.night,
        primaryContainer = wash(0.6f), onPrimaryContainer = text,
        secondary = p.accent, onSecondary = p.night,
        secondaryContainer = lerp(p.night, p.accentDeep, 0.55f), onSecondaryContainer = p.accentSoft,
        tertiary = p.accent, onTertiary = Color.White,
        tertiaryContainer = lerp(p.night, p.accentDeep, 0.55f), onTertiaryContainer = p.accentSoft,
        background = p.night, onBackground = text,
        surface = p.night, onSurface = text,
        surfaceVariant = wash(0.3f), onSurfaceVariant = lerp(p.inkLight, text, 0.45f).copy(alpha = 0.85f),
        surfaceBright = wash(0.55f), surfaceDim = p.night,
        surfaceContainerLowest = wash(0.14f),
        surfaceContainerLow = wash(0.2f),
        surfaceContainer = wash(0.26f),
        surfaceContainerHigh = wash(0.34f),
        surfaceContainerHighest = wash(0.42f),
        outline = wash(0.75f), outlineVariant = wash(0.38f),
        inverseSurface = text, inverseOnSurface = p.night, inversePrimary = p.ink,
    )
}

/** Mood colours: low mood = cool teal, high mood = warm coral. Same in every palette so the chart reads the same. */
val MoodLow = Color(0xFF2E7D8A)
val MoodHigh = Color(0xFFF08A5D)

@OptIn(ExperimentalTextApi::class)
private fun fraunces(weight: Int) = Font(
    R.font.fraunces,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.Setting("SOFT", 100f), // rounder terminals
        FontVariation.Setting("opsz", 48f),
    ),
)

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: Int) = Font(
    R.font.nunito,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Serif for headings and journal text. */
val Serif = FontFamily(fraunces(350), fraunces(400), fraunces(500), fraunces(600))
/** Rounded sans for everything else. */
val Rounded = FontFamily(nunito(400), nunito(500), nunito(600), nunito(700), nunito(800))

private val base = Typography()
private val JournalTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = Serif, fontWeight = FontWeight(350), fontSize = 64.sp, lineHeight = 70.sp),
    displayMedium = base.displayMedium.copy(fontFamily = Serif, fontWeight = FontWeight(400)),
    displaySmall = base.displaySmall.copy(fontFamily = Serif, fontWeight = FontWeight(400)),
    headlineLarge = base.headlineLarge.copy(fontFamily = Serif, fontWeight = FontWeight(450)),
    headlineMedium = base.headlineMedium.copy(fontFamily = Serif, fontWeight = FontWeight(450), fontSize = 30.sp, lineHeight = 34.sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = Serif, fontWeight = FontWeight(450), fontSize = 26.sp, lineHeight = 31.sp),
    titleLarge = base.titleLarge.copy(fontFamily = Serif, fontWeight = FontWeight(500), fontSize = 22.sp),
    titleMedium = base.titleMedium.copy(fontFamily = Serif, fontWeight = FontWeight(500), fontSize = 19.sp, lineHeight = 25.sp),
    titleSmall = base.titleSmall.copy(fontFamily = Rounded, fontWeight = FontWeight.Bold),
    bodyLarge = base.bodyLarge.copy(fontFamily = Rounded, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = Rounded, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(fontFamily = Rounded),
    labelLarge = base.labelLarge.copy(fontFamily = Rounded, fontWeight = FontWeight.Bold, fontSize = 15.sp),
    labelMedium = base.labelMedium.copy(fontFamily = Rounded, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
    labelSmall = base.labelSmall.copy(fontFamily = Rounded, fontWeight = FontWeight.Bold),
)

/** Long-form journal text: the transcript and typed entries. */
val ReadingStyle = TextStyle(fontFamily = Serif, fontWeight = FontWeight(400), fontSize = 17.sp, lineHeight = 28.sp)
/** Small caps-style section labels ("MOOD", "TRANSCRIPT"). */
val SectionStyle = TextStyle(fontFamily = Rounded, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.12.em)

private val JournalShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** True when the app is drawing its dark ("Night tide") look. */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun JournalTheme(choice: ThemeChoice, darkMode: DarkMode, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = when (darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    val palette = choice.palette()
    val scheme: ColorScheme = when {
        palette == null -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkScheme(palette)
        else -> lightScheme(palette)
    }
    // Status and navigation bar icons follow the app's setting, not the phone's.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = scheme, typography = JournalTypography, shapes = JournalShapes, content = content)
    }
}
