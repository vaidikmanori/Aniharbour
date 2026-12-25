package io.github.bl1eaker.aniworld.ui

import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val lightColors = lightColorScheme(
    primary = Color(0xFF414FAE), onPrimary = Color.White,
    background = Color(0xFFF4F5FC), surface = Color.White,
    primaryContainer = Color(0xFFE4E8FF), onPrimaryContainer = Color(0xFF202C71),
    outlineVariant = Color(0xFFD6DBF0),
)
private val darkColors = darkColorScheme(
    primary = Color(0xFFB7C3FF), onPrimary = Color(0xFF14215E),
    background = Color(0xFF101324), surface = Color(0xFF1C2138),
    primaryContainer = Color(0xFF2B366B), onPrimaryContainer = Color(0xFFE7EAFF),
    outlineVariant = Color(0xFF3D4664),
)
internal val panelShape = RoundedCornerShape(18.dp)
internal val actionSize = Modifier.fillMaxWidth().heightIn(min = 52.dp)

@Composable
internal fun AniharbourTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors,
        content = content)
}

@Composable
internal fun SectionTitle(title: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}
