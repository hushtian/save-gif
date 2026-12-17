package app.savegif

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Blue = Color(0xFF1D4ED8)
private val Ink = Color(0xFF1C1917)
private val Paper = Color(0xFFE7E4DE)

private val Colors = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
)

@Composable
fun SaveGifTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
