package io.github.bl1eaker.aniworld.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.bl1eaker.aniworld.CaptionRenderer
import io.github.bl1eaker.aniworld.R
import io.github.bl1eaker.aniworld.SubtitlePosition
import io.github.bl1eaker.aniworld.SubtitleSettings
import io.github.bl1eaker.aniworld.SubtitleSize
import kotlin.math.roundToInt

@Composable
internal fun SubtitleStyleEditor(settings: SubtitleSettings, update: (SubtitleSettings) -> Unit) {
    var light by rememberSaveable { mutableStateOf(false) }
    val layout = settings.layout
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Preview", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = light, onClick = { light = true }, label = { Text("Light") })
                FilterChip(selected = !light, onClick = { light = false }, label = { Text("Dark") })
            }
        }
        CaptionPreview(settings, light)
        Text("Font size", style = MaterialTheme.typography.titleSmall)
        StyleChoices(SubtitleSize.entries, layout.size, { it.label }) {
            update(settings.copy(layout = layout.copy(size = it)))
        }
        Text("Position", style = MaterialTheme.typography.titleSmall)
        StyleChoices(SubtitlePosition.entries, layout.position, { it.label }) {
            update(settings.copy(layout = layout.copy(position = it)))
        }
        TextButton(
            onClick = {
                light = false
                update(settings.resetStyle())
            },
            modifier = Modifier.align(Alignment.End),
        ) { Text("Reset to defaults") }
    }
}

@Composable
private fun <T> StyleChoices(options: List<T>, selected: T, label: (T) -> String, choose: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            val active = option == selected
            Surface(
                selected = active, onClick = { choose(option) },
                shape = MaterialTheme.shapes.medium,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = Role.RadioButton },
            ) {
                Box(Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
                    Text(label(option), style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

private const val FRAME_WIDTH = 1280
private const val FRAME_HEIGHT = 720

@Composable
private fun CaptionPreview(settings: SubtitleSettings, light: Boolean) {
    val position = settings.layout.position
    val text = remember(settings.background, settings.layout) {
        CaptionRenderer(FRAME_WIDTH, FRAME_HEIGHT, settings.background, settings.layout)
            .render("Meet me by the lake\nbefore the last train.").asImageBitmap()
    }
    val description = "${settings.layout.size.label} subtitles, ${position.label}, " +
        "${settings.background.label} background on a ${if (light) "light" else "dark"} scene"
    Box(Modifier.fillMaxWidth().aspectRatio(FRAME_WIDTH.toFloat() / FRAME_HEIGHT)
        .clip(MaterialTheme.shapes.medium).semantics { contentDescription = description }) {
        Image(painterResource(R.drawable.twilight), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        // Only the sample scene changes brightness. The caption uses the actual export colors.
        val tint = if (light) Color(0xA6FFF8E9) else Color(0x33051131)
        Canvas(Modifier.matchParentSize().background(tint)) {
            val scale = size.width / FRAME_WIDTH
            val width = (text.width * scale).roundToInt()
            val height = (text.height * scale).roundToInt()
            val top = position.top(size.height, height.toFloat()).roundToInt()
            drawImage(text, dstOffset = IntOffset(((size.width - width) / 2).roundToInt(), top),
                dstSize = IntSize(width, height))
        }
    }
}
