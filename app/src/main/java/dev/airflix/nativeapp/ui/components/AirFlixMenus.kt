package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val settingsCard = AirFlixSurface
internal val menuSurface = AirFlixRaised

@Composable
internal fun AirFlixMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded, onDismissRequest, modifier = modifier, containerColor = menuSurface,
        shape = AirFlixCardShape, tonalElevation = 0.dp, shadowElevation = 8.dp,
        border = BorderStroke(.5.dp, AirFlixEdge)) {
        val column = this
        ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp)) { column.content() }
    }
}

@Composable
internal fun AirFlixAlert(onDismissRequest: () -> Unit, title: @Composable () -> Unit, text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null) {
    AlertDialog(onDismissRequest = onDismissRequest, shape = MaterialTheme.shapes.large,
        containerColor = menuSurface, titleContentColor = Color.White, textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), title) },
        text = { ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), text) },
        confirmButton = confirmButton, dismissButton = dismissButton)
}
