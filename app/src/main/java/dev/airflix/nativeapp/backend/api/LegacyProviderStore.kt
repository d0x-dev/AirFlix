package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Downloads and persists the original AirFlix provider module bundle. */
internal class LegacyProviderStore(private val context: Context) {
    private val root = File(context.filesDir, "legacy-providers")
    private val prefs = context.getSharedPreferences("legacy-provider-state", Context.MODE_PRIVATE)
    private val base = "https://raw.githubusercontent.com/d0x-dev/airflix-providers/refs/heads/main"
    private val required = listOf("posts", "meta", "stream", "catalog")

    fun isInstalled(value: String): Boolean = File(root, "$value/manifest.json").isFile
    fun installedValues(): Set<String> = prefs.getStringSet("installed", emptySet())?.toSet() ?: emptySet()

    suspend fun install(value: String, version: String) = withContext(Dispatchers.IO) {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid provider identifier" }
        val destination = File(root, value)
        val staging = File(root, "$value.tmp")
        staging.deleteRecursively()
        require(staging.mkdirs()) { "Unable to create provider cache" }
        try {
            val files = required + "episodes"
            for (file in files) {
                val url = "$base/dist/$value/$file.js"
                try {
                    val content = if (value == "airflix") context.assets.open("legacy/$file.js").bufferedReader().use { it.readText() } else fetchText(url, 2_000_000)
                    require(content.isNotBlank()) { "Empty module" }
                    File(staging, "$file.js").writeText(content, Charsets.UTF_8)
                } catch (e: Exception) {
                    if (file in required) throw IllegalStateException("Could not download $file.js for $value: ${e.message}", e)
                }
            }
            val manifest = JSONObject().put("value", value).put("version", version)
                .put("installedAt", System.currentTimeMillis())
                .put("files", required.associateWith { "$it.js" })
            File(staging, "manifest.json").writeText(manifest.toString(), Charsets.UTF_8)
            destination.deleteRecursively()
            check(staging.renameTo(destination)) { "Could not commit provider files" }
            val values = installedValues() + value
            prefs.edit().putStringSet("installed", values).apply()
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
    }

    fun remove(value: String) {
        File(root, value).deleteRecursively()
        prefs.edit().putStringSet("installed", installedValues() - value).apply()
    }

    private fun fetchText(address: String, maxBytes: Int): String {
        val url = URL(address)
        require(url.protocol == "https" && url.host == "raw.githubusercontent.com") { "Provider source URL rejected" }
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            val output = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(output.size() + n <= maxBytes) { "Provider module too large" }
                    output.write(buffer, 0, n)
                }
            }
            return output.toString("UTF-8")
        } finally { connection.disconnect() }
    }
}
