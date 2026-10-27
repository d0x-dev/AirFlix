package dev.airflix.nativeapp.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.*
import dev.airflix.nativeapp.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Composable
internal fun EpisodeDownloadPicker(item: ProviderContentRef, target: StreamTarget, manager: NativeProviderManager, close: () -> Unit) {
    val title = listOf(item.title, target.title).distinct().joinToString(" · ")
    var choices by remember(target) { mutableStateOf(emptyList<Source>()) }
    var status by remember(target) { mutableStateOf("Finding download sources…") }
    var error by remember(target) { mutableStateOf("") }
    var attempt by remember(target) { mutableIntStateOf(0) }
    LaunchedEffect(target, attempt) {
        error = ""
        try {
            val result = resolveEpisode(item.provider, target, manager) { status = it }
            choices = result.alternatives.ifEmpty { listOf(result) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Could not load download sources."
        }
    }
    DownloadSourceDialog(title, "Download ${target.title}", choices, status, error,
        retry = { attempt++ }, close = close, artwork = item.image)
}

private fun extractSizeFromLabel(label: String): String? {
    val match = Regex("""(?i)\b(\d+(?:\.\d+)?\s*(?:GB|MB|KB|GiB|MiB))\b""").find(label)
    return match?.value?.uppercase()
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    val mb = bytes / (1024.0 * 1024.0)
    val kb = bytes / 1024.0
    return when {
        gb >= 1.0 -> String.format(java.util.Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(java.util.Locale.US, "%.0f MB", mb)
        else -> String.format(java.util.Locale.US, "%.0f KB", kb)
    }
}

@Composable
internal fun DownloadSourceDialog(
    title: String, heading: String, choices: List<Source>, status: String = "",
    loadError: String = "", retry: (() -> Unit)? = null, close: () -> Unit,
    onQueued: (NativeDownloadRecord) -> Unit = {},
    artwork: String = "",
) {
    val context = LocalContext.current
    var enqueueError by remember { mutableStateOf("") }
    val error = enqueueError.ifBlank { loadError }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    val notificationPermission = android.Manifest.permission.POST_NOTIFICATIONS

    val sizes = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(choices) {
        withContext(Dispatchers.IO) {
            choices.forEach { src ->
                val labelSize = extractSizeFromLabel(src.label)
                if (labelSize != null) {
                    sizes[src.url] = labelSize
                } else if (src.url.startsWith("http://", ignoreCase = true) || src.url.startsWith("https://", ignoreCase = true)) {
                    try {
                        val client = OkHttpClient.Builder()
                            .connectTimeout(3, TimeUnit.SECONDS)
                            .readTimeout(3, TimeUnit.SECONDS)
                            .followRedirects(true)
                            .build()
                        val req = Request.Builder()
                            .url(src.url)
                            .head()
                            .apply {
                                src.headers.forEach { (k, v) -> addHeader(k, v) }
                            }
                            .build()
                        val resp = client.newCall(req).execute()
                        val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        resp.close()
                        if (length > 0) {
                            sizes[src.url] = formatByteSize(length)
                        }
                    } catch (_: Exception) {}
                }
            }
        }
    }

    AppleGlassDialog(
        title = heading,
        onClose = close,
    ) {
        if (error.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                if (retry != null && choices.isEmpty()) {
                    TextButton(onClick = retry) {
                        Text("Retry", color = Color.White)
                    }
                }
            }
        }

        if (choices.isEmpty() && error.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = status.ifBlank { "Finding download sources…" },
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.5.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(choices) { source ->
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (isPressed) 0.96f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        label = "downloadItemScale",
                    )
                    val sizeBadge = sizes[source.url] ?: extractSizeFromLabel(source.label)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isPressed) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(color = Color.White.copy(alpha = 0.18f)),
                            ) {
                                try {
                                    val record = NativeDownloadRepository(context).enqueue(title, source, artwork)
                                    onQueued(record)
                                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                        context.checkSelfPermission(notificationPermission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                        permission.launch(notificationPermission)
                                    Toast.makeText(context, "Added to Downloads", Toast.LENGTH_SHORT).show()
                                    close()
                                } catch (failure: Exception) {
                                    enqueueError = failure.localizedMessage ?: "Could not queue download."
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = "Download",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                        Text(
                            text = source.label,
                            modifier = Modifier
                                .weight(1f)
                                .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1200),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                        )
                        if (!sizeBadge.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = sizeBadge,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
