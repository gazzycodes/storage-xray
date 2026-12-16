package io.github.gazzycodes.storagexray.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.gazzycodes.storagexray.core.Category
import io.github.gazzycodes.storagexray.core.Safety

/** The three looks, picked in Settings. */
enum class ThemeMode(val label: String, val blurb: String) {
    DARK("Dark", "Deep navy with cyan light"),
    LIGHT("Light", "Clean and bright for daylight"),
    GEEK("Geek", "Green phosphor terminal, all monospace"),
}

data class Palette(
    val bg: Color, val panel: Color, val panel2: Color, val line: Color,
    val text: Color, val dim: Color, val faint: Color,
    val cyan: Color, val violet: Color, val green: Color, val amber: Color, val red: Color, val pink: Color, val blue: Color, val teal: Color, val orange: Color,
    val light: Boolean = false, val mono: Boolean = false,
)

val DarkPalette = Palette(
    bg = Color(0xFF07090F), panel = Color(0xFF0E1220), panel2 = Color(0xFF141A2C), line = Color(0xFF1F2740),
    text = Color(0xFFE8ECF4), dim = Color(0xFF8B93A7), faint = Color(0xFF5A6277),
    cyan = Color(0xFF3DF5FF), violet = Color(0xFF8A7DFF), green = Color(0xFF4ADE80), amber = Color(0xFFFBBF24),
    red = Color(0xFFF87171), pink = Color(0xFFF472B6), blue = Color(0xFF60A5FA), teal = Color(0xFF2DD4BF), orange = Color(0xFFFB923C),
)

val LightPalette = Palette(
    bg = Color(0xFFF3F5FA), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFEAEEF6), line = Color(0xFFD8DEEA),
    text = Color(0xFF0E1422), dim = Color(0xFF566074), faint = Color(0xFF8A93A6),
    cyan = Color(0xFF0784A8), violet = Color(0xFF5B4BE0), green = Color(0xFF15803D), amber = Color(0xFFB45309),
    red = Color(0xFFDC2626), pink = Color(0xFFDB2777), blue = Color(0xFF2563EB), teal = Color(0xFF0F9488), orange = Color(0xFFEA580C),
    light = true,
)

val GeekPalette = Palette(
    bg = Color(0xFF000000), panel = Color(0xFF040A05), panel2 = Color(0xFF09140B), line = Color(0xFF15361C),
    text = Color(0xFFC6FFD2), dim = Color(0xFF63B275), faint = Color(0xFF356B41),
    cyan = Color(0xFF39FF6A), violet = Color(0xFF00E0A4), green = Color(0xFFB4FF5A), amber = Color(0xFFFFC94A),
    red = Color(0xFFFF5C5C), pink = Color(0xFFFF6AD5), blue = Color(0xFF4AD7FF), teal = Color(0xFF5AFFD9), orange = Color(0xFFFF9F43),
    mono = true,
)

fun paletteFor(mode: ThemeMode) = when (mode) { ThemeMode.DARK -> DarkPalette; ThemeMode.LIGHT -> LightPalette; ThemeMode.GEEK -> GeekPalette }

/**
 * The app's colours. They read from a Compose state, so switching the theme in Settings repaints
 * every screen straight away. The names are historical: in Geek mode "Cyan" is phosphor green.
 */
object X {
    var palette by mutableStateOf(DarkPalette)
    var mode by mutableStateOf(ThemeMode.DARK)
        private set

    fun use(m: ThemeMode) { mode = m; palette = paletteFor(m) }

    val Bg get() = palette.bg
    val Panel get() = palette.panel
    val Panel2 get() = palette.panel2
    val Line get() = palette.line
    val Text get() = palette.text
    val Dim get() = palette.dim
    val Faint get() = palette.faint
    val Cyan get() = palette.cyan
    val Violet get() = palette.violet
    val Green get() = palette.green
    val Amber get() = palette.amber
    val Red get() = palette.red
    val Pink get() = palette.pink
    val Blue get() = palette.blue
    val Glow get() = Brush.linearGradient(listOf(Cyan, Violet))
    val isLight get() = palette.light

    fun safety(s: Safety) = when (s) { Safety.SAFE -> Green; Safety.CHECK -> Amber; Safety.CAREFUL -> Red }

    fun category(c: Category) = when (c) {
        Category.PHOTOS -> Cyan
        Category.CHATS -> Green
        Category.AUDIO -> Pink
        Category.DOCUMENTS -> Blue
        Category.DOWNLOADS -> Amber
        Category.APKS -> Red
        Category.OTHER -> Faint
    }

    /** A stable colour per app or folder name, for charts. */
    fun keyed(key: String): Color {
        val p = palette
        val list = listOf(p.cyan, p.violet, p.green, p.amber, p.pink, p.blue, p.teal, p.orange)
        return list[Math.floorMod(key.hashCode(), list.size)]
    }
}

private fun typography(p: Palette): Typography {
    val body = if (p.mono) FontFamily.Monospace else FontFamily.Default
    val mono = FontFamily.Monospace
    return Typography(
        displayLarge = TextStyle(fontSize = if (p.mono) 40.sp else 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = p.text, fontFamily = body),
        headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = p.text, fontFamily = body),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.text, fontFamily = body),
        titleMedium = TextStyle(fontSize = if (p.mono) 15.sp else 16.sp, fontWeight = FontWeight.SemiBold, color = p.text, fontFamily = body),
        bodyLarge = TextStyle(fontSize = if (p.mono) 14.sp else 15.sp, color = p.text, lineHeight = 21.sp, fontFamily = body),
        bodyMedium = TextStyle(fontSize = if (p.mono) 13.sp else 14.sp, color = p.dim, lineHeight = 19.sp, fontFamily = body),
        bodySmall = TextStyle(fontSize = 12.sp, color = p.dim, fontFamily = body),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = body),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = body),
        labelSmall = TextStyle(fontSize = 11.sp, fontFamily = mono, letterSpacing = 1.5.sp, color = p.cyan, fontWeight = FontWeight.Medium),
    )
}

@Composable
fun XrayTheme(content: @Composable () -> Unit) {
    val p = X.palette
    val scheme = if (p.light) lightColorScheme(
        primary = p.cyan, onPrimary = Color.White, secondary = p.violet, onSecondary = Color.White,
        background = p.bg, onBackground = p.text, surface = p.panel, onSurface = p.text,
        surfaceVariant = p.panel2, onSurfaceVariant = p.dim, outline = p.line, error = p.red,
        surfaceContainer = p.panel, surfaceContainerHigh = p.panel, surfaceContainerHighest = p.panel2,
        surfaceContainerLow = p.panel, secondaryContainer = p.panel2, onSecondaryContainer = p.cyan,
    ) else darkColorScheme(
        primary = p.cyan, onPrimary = p.bg, secondary = p.violet, onSecondary = p.bg,
        background = p.bg, onBackground = p.text, surface = p.panel, onSurface = p.text,
        surfaceVariant = p.panel2, onSurfaceVariant = p.dim, outline = p.line, error = p.red,
        surfaceContainer = p.panel, surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.panel2,
        surfaceContainerLow = p.panel, secondaryContainer = p.panel2, onSecondaryContainer = p.cyan,
    )
    MaterialTheme(colorScheme = scheme, typography = typography(p), content = content)
}
