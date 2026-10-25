package dev.airflix.nativeapp
import android.net.Uri
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
data class Movie(
    val id: String,
    val title: String,
    val poster: String,
    val backdrop: String,
    val overview: String,
    val rating: String,
    val type: String = "movie",
    val year: String = "",
    val genres: List<String> = emptyList(),
)
internal suspend fun fetchPopular():List<Movie> = withContext(Dispatchers.IO) {
    val connection=URL("https://v3-cinemeta.strem.io/catalog/movie/top.json").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout=12000; connection.readTimeout=12000
        if(connection.responseCode !in 200..299) error("Catalog request failed (HTTP ${connection.responseCode}).")
        val results=JSONObject(connection.inputStream.bufferedReader().use{it.readText()}).optJSONArray("metas") ?: return@withContext emptyList()
        (0 until results.length()).map { i -> results.getJSONObject(i).let { item ->
            val poster=item.optString("poster").takeUnless{it=="null"}.orEmpty()
            val background=item.optString("background").takeIf{it.isNotBlank()&&it!="null"}?:poster
            val rating=item.optDouble("imdbRating",0.0)
            Movie(item.optString("id",i.toString()),item.optString("name","Untitled"),poster,background,item.optString("description").takeUnless{it=="null"}.orEmpty(),"%.1f".format(rating))
        } }
    } finally { connection.disconnect() }
}

internal suspend fun searchMovies(query: String, catalogType: String, sortByRating: Boolean = true): List<Movie> {
    val matches = catalogMovies(catalogType, "search=${Uri.encode(query)}")
    return if (sortByRating) matches.sortedByDescending { it.rating.toFloatOrNull() ?: 0f } else matches
}

internal suspend fun browseMoviesByGenre(genre: String, catalogType: String, offset: Int): List<Movie> =
    catalogMovies(catalogType, "genre=${Uri.encode(genre)}&skip=$offset")

private val catalogClient = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()

private suspend fun catalogMovies(catalogType: String, filters: String): List<Movie> {
    val request = Request.Builder()
        .url("https://v3-cinemeta.strem.io/catalog/$catalogType/top/$filters.json")
        .build()
    val rows = suspendCancellableCoroutine { continuation ->
        val call = catalogClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resumeWith(runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("Catalog request failed (HTTP ${it.code}).")
                        val bytes = it.peekBody(2_000_001).bytes()
                        if (bytes.size > 2_000_000) throw IOException("Catalog response is too large.")
                        JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("metas") ?: JSONArray()
                    }
                })
            }
        })
    }
    return (0 until rows.length()).mapNotNull { index ->
        rows.optJSONObject(index)?.let { item ->
            val type = item.optString("type").ifBlank { catalogType }
            Movie(
                item.optString("id"),
                item.optString("name"),
                item.optString("poster"),
                item.optString("background").ifBlank { item.optString("poster") },
                item.optString("description"),
                item.optString("imdbRating", "—"),
                type,
                item.optString("releaseInfo").ifBlank { item.optString("year") },
                item.optJSONArray("genre")?.let { genres ->
                    (0 until genres.length()).mapNotNull { genreIndex -> genres.optString(genreIndex).takeIf(String::isNotBlank) }
                }.orEmpty(),
            )
        }
    }.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.id }
}

internal suspend fun fetchJson(address: String): JSONObject = withContext(Dispatchers.IO) { JSONObject(fetchJsonText(address)) }

internal suspend fun fetchJsonArray(address: String): JSONArray = withContext(Dispatchers.IO) { JSONArray(fetchJsonText(address)) }

private fun fetchJsonText(address: String): String {
    val url = URL(address)
    require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null) { "Use an HTTPS URL." }
    val connection = url.openConnection() as HttpsURLConnection
    return try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        require(connection.responseCode in 200..299) { "Server returned HTTP ${connection.responseCode}" }
        connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= 2_000_000) { "Response too large" }
                output.write(buffer, 0, count)
            }
            output.toString("UTF-8")
        }
    } finally {
        connection.disconnect()
    }
}
