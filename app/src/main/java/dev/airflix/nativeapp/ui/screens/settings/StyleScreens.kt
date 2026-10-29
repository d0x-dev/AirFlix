package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun StyleToggle(label: String, key: String, default: Boolean) {
    val prefs = LocalContext.current.getSharedPreferences("style", 0)
    var checked by remember { mutableStateOf(prefs.getBoolean(key, default)) }
    ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked, { checked = it; prefs.edit().putBoolean(key, it).apply() }) })
}

@Composable
internal fun SubtitlePreview() {
    val prefs = LocalContext.current.getSharedPreferences("style", 0)
    var size by remember { mutableFloatStateOf(prefs.getFloat("captionSize", 20f)) }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("captionOpacity", 1f)) }
    Box(Modifier.fillMaxWidth().height(136.dp).background(Color.Black, RoundedCornerShape(18.dp)), Alignment.Center) { Text("Subtitle preview", color = Color.White.copy(alpha = opacity), fontSize = size.sp) }
    Text("Text", color = accent)
    Text("Font size · ${size.toInt()} sp"); Slider(size, { size = it }, valueRange = 12f..36f, onValueChangeFinished = { prefs.edit().putFloat("captionSize", size).apply() })
    Text("Opacity · ${(100 * opacity).toInt()}%"); Slider(opacity, { opacity = it }, valueRange = .25f..1f, onValueChangeFinished = { prefs.edit().putFloat("captionOpacity", opacity).apply() })
}
