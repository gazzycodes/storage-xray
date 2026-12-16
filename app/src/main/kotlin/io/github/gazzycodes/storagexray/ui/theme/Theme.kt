package io.github.gazzycodes.storagexray.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.gazzycodes.storagexray.core.Category
import io.github.gazzycodes.storagexray.core.Safety

object X {
    val Bg = Color(0xFF07090F)
    val Panel = Color(0xFF0E1220)
    val Panel2 = Color(0xFF141A2C)
    val Line = Color(0xFF1F2740)
    val Text = Color(0xFFE8ECF4)
    val Dim = Color(0xFF8B93A7)
    val Faint = Color(0xFF5A6277)
    val Cyan = Color(0xFF3DF5FF)
    val Violet = Color(0xFF8A7DFF)
    val Green = Color(0xFF4ADE80)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFF87171)
    val Pink = Color(0xFFF472B6)
    val Blue = Color(0xFF60A5FA)
    val Glow = Brush.linearGradient(listOf(Cyan, Violet))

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
        val palette = listOf(Cyan, Violet, Green, Amber, Pink, Blue, Color(0xFF2DD4BF), Color(0xFFFB923C))
        return palette[Math.floorMod(key.hashCode(), palette.size)]
    }
}

private val mono = FontFamily.Monospace

private val type = Typography(
    displayLarge = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = X.Text),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = X.Text),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = X.Text),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = X.Text),
    bodyLarge = TextStyle(fontSize = 15.sp, color = X.Text, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, color = X.Dim, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, color = X.Dim),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontFamily = mono, letterSpacing = 1.5.sp, color = X.Cyan, fontWeight = FontWeight.Medium),
)

@Composable
fun XrayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = X.Cyan, onPrimary = X.Bg, secondary = X.Violet, onSecondary = X.Bg,
            background = X.Bg, onBackground = X.Text, surface = X.Panel, onSurface = X.Text,
            surfaceVariant = X.Panel2, onSurfaceVariant = X.Dim, outline = X.Line, error = X.Red,
            surfaceContainer = X.Panel, surfaceContainerHigh = X.Panel2, surfaceContainerHighest = X.Panel2,
            surfaceContainerLow = X.Panel, secondaryContainer = X.Panel2, onSecondaryContainer = X.Cyan,
        ),
        typography = type,
        content = content,
    )
}
