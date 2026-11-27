package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.os.Build
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

private const val RELEASES_API = "https://api.github.com/repos/d0x-dev/AirFlix/releases/latest"
private const val RELEASES_PAGE = "https://github.com/d0x-dev/AirFlix/releases"
private const val CHECK_ON_STARTUP = "checkForUpdatesOnStartup"
private val versionPattern = Regex("""[vV]?(\d+(?:\.\d+)*)(?:\+[0-9A-Za-z.-]+)?""")
private val releaseClient = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()

internal data class AirFlixRelease(val tag: String, val notes: String)

internal class AppUpdateState(context: Context) {
    private val preferences = context.getSharedPreferences("style", Context.MODE_PRIVATE)
    val versionName = installedVersion(context)
    var checkOnStartup by mutableStateOf(preferences.getBoolean(CHECK_ON_STARTUP, true))
        private set
    var checking by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var available by mutableStateOf<AirFlixRelease?>(null)
        private set

    fun setStartupCheck(enabled: Boolean) {
        checkOnStartup = enabled
        preferences.edit().putBoolean(CHECK_ON_STARTUP, enabled).apply()
    }

    suspend fun check(manual: Boolean) {
        if (checking) return
        checking = true
        status = ""
        try {
            available = withContext(Dispatchers.IO) {
                val request = Request.Builder().url(RELEASES_API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "AirFlix/$versionName")
                    .build()
                releaseClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Empty GitHub response")
                    newerAirFlixRelease(versionName, JSONObject(body.string()))
                }
            }
            if (manual && available == null) status = "AirFlix is up to date"
        } catch (_: IOException) {
            if (manual) status = "Couldn’t check GitHub. Tap to retry."
        } catch (_: JSONException) {
            if (manual) status = "Couldn’t read the GitHub release. Tap to retry."
        } finally {
            checking = false
        }
    }

    fun dismiss() {
        available = null
    }
}

@Suppress("DEPRECATION")
private fun installedVersion(context: Context): String {
    val packages = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= 33) {
        packages.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        packages.getPackageInfo(context.packageName, 0)
    }
    return info.versionName.orEmpty()
}

internal fun newerAirFlixRelease(installed: String, release: JSONObject): AirFlixRelease? {
    val tag = release.optString("tag_name").trim()
    val local = versionParts(installed)
    val remote = versionParts(tag)
    for (index in 0 until maxOf(local.size, remote.size)) {
        val localPart = local.getOrElse(index) { 0 }
        val remotePart = remote.getOrElse(index) { 0 }
        if (remotePart < localPart) return null
        if (remotePart > localPart) {
            val notes = if (release.isNull("body")) "" else release.optString("body").trim()
            return AirFlixRelease(tag, notes)
        }
    }
    return null
}

private fun versionParts(version: String): List<Int> {
    val parts = versionPattern.matchEntire(version)?.groupValues?.get(1)
        ?: throw IOException("Unrecognized release version")
    return parts.split('.').map { it.toIntOrNull() ?: throw IOException("Release version is out of range") }
}

@Composable
internal fun AppUpdatePrompt(updates: AppUpdateState) {
    val release = updates.available ?: return
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    AirFlixAlert(
        onDismissRequest = updates::dismiss,
        title = { Text("AirFlix ${release.tag} is available") },
        text = {
            Box(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text(release.notes.ifBlank { "Open GitHub to view this release." })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    uriHandler.openUri("$RELEASES_PAGE/tag/${android.net.Uri.encode(release.tag)}")
                    updates.dismiss()
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, "Couldn’t open GitHub", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Open GitHub") }
        },
        dismissButton = { TextButton(onClick = updates::dismiss) { Text("Later") } },
    )
}
