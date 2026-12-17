package pl.mariusz.runner.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ground = Color(0xFF1C0D09)
val Panel = Color(0xFF33170F)
val Brick = Color(0xFFB23C26)
val Yellow = Color(0xFFFFE14D)
val Ink = Color(0xFFFFFFFF)
val Muted = Color(0xFFD9BDB4)

private val colors = darkColorScheme(
    primary = Yellow, onPrimary = Ground,
    secondary = Brick, onSecondary = Ink,
    secondaryContainer = Yellow, onSecondaryContainer = Ground,
    background = Ground, onBackground = Ink,
    surface = Ground, onSurface = Ink,
    surfaceVariant = Panel, onSurfaceVariant = Muted,
    surfaceContainerHigh = Panel, surfaceContainerHighest = Panel,
    outline = Muted,
)

/** Cyfry o stałej szerokości, żeby licznik nie skakał. */
fun digits(size: Int) = TextStyle(
    fontSize = size.sp, lineHeight = size.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
)

@Composable
fun RunnerTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 72.dp), colors = ButtonDefaults.buttonColors(Yellow, Ground)) {
        Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier.heightIn(min = 52.dp), border = BorderStroke(1.dp, Muted)) {
        Text(text, fontSize = 17.sp, color = Ink)
    }
}
