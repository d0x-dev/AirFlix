package dev.airflix.nativeapp.ui.screens

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.airflix.nativeapp.backend.updates.AppUpdateManager
import dev.airflix.nativeapp.backend.updates.GithubReleaseInfo
import dev.airflix.nativeapp.ui.components.AppUpdatePopupDialog
import java.io.IOException

private const val CHECK_ON_STARTUP = "checkForUpdatesOnStartup"

internal class AppUpdateState(context: Context) {
    private val preferences = context.getSharedPreferences("style", Context.MODE_PRIVATE)
    val versionName = AppUpdateManager.installedVersion
    var checkOnStartup by mutableStateOf(preferences.getBoolean(CHECK_ON_STARTUP, true))
        private set
    var checking by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var available by mutableStateOf<GithubReleaseInfo?>(null)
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
            val result = AppUpdateManager.checkNow()
            available = result
            if (manual && result == null) {
                status = "AirFlix is up to date"
            }
        } catch (_: IOException) {
            if (manual) status = "Couldn’t check GitHub. Tap to retry."
        } catch (_: Exception) {
            if (manual) status = "Couldn’t read the GitHub release. Tap to retry."
        } finally {
            checking = false
        }
    }

    fun dismiss() {
        available = null
        AppUpdateManager.dismiss()
    }
}

@Composable
internal fun AppUpdatePrompt(updates: AppUpdateState) {
    val managerUpdate by AppUpdateManager.availableUpdate.collectAsStateWithLifecycle()
    val release = managerUpdate ?: updates.available ?: return

    AppUpdatePopupDialog(
        release = release,
        onDismiss = updates::dismiss,
    )
}
