package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal data class TvProgram(
    val id: String,
    val channelId: String,
    val channelName: String,
    val channelCountry: String,
    val title: String,
    val subtitle: String?,
    val description: String,
    val categories: List<String>,
    val image: String?,
    val startUtc: String,
    val stopUtc: String,
    val streamChannel: IptvChannel? = null,
) {
    val isMovie: Boolean
        get() = categories.any {
            it.contains("movie", true) || it.contains("film", true) || it.contains("cinema", true)
        }

    val isSeries: Boolean
        get() = categories.any {
            it.contains("series", true) || it.contains("episode", true) || it.contains("drama", true) || it.contains("soap", true)
        }

    val isShow: Boolean
        get() = !isMovie && !isSeries

    fun formattedTimeRange(): String {
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val startDate = parser.parse(startUtc) ?: return ""
            val stopDate = parser.parse(stopUtc) ?: return ""
            val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
            "${formatter.format(startDate)} - ${formatter.format(stopDate)}"
        }.getOrDefault("")
    }

    fun isCurrentlyAir(): Boolean {
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val start = parser.parse(startUtc)?.time ?: return false
            val stop = parser.parse(stopUtc)?.time ?: return false
            val now = System.currentTimeMillis()
            now in start..stop
        }.getOrDefault(false)
    }

    fun progressFraction(): Float {
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val start = parser.parse(startUtc)?.time ?: return 0.5f
            val stop = parser.parse(stopUtc)?.time ?: return 0.5f
            val now = System.currentTimeMillis()
            if (now < start) 0f
            else if (now > stop) 1f
            else (now - start).toFloat() / (stop - start).toFloat()
        }.getOrDefault(0.5f)
    }
}

internal class TvScheduleService(context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val scheduleCache = ConcurrentHashMap<String, List<TvProgram>>()
    private val channelIdCache = ConcurrentHashMap<String, String>()
    private val cacheDir = File(context.applicationContext.cacheDir, "tvschedule").apply { mkdirs() }

    suspend fun getScheduleForChannel(channel: IptvChannel): List<TvProgram> = withContext(Dispatchers.IO) {
        val cacheKey = "${channel.country}_${channel.name}"
        scheduleCache[cacheKey]?.let { return@withContext it }

        // Find channel id on tvschedule
        val channelId = resolveChannelId(channel) ?: return@withContext emptyList()

        // Fetch schedule (try today, then yesterday)
        val programs = fetchChannelSchedule(channelId, channel)
        if (programs.isNotEmpty()) {
            scheduleCache[cacheKey] = programs
        }
        programs
    }

    suspend fun getCurrentProgram(channel: IptvChannel): TvProgram? = withContext(Dispatchers.IO) {
        val schedule = getScheduleForChannel(channel)
        if (schedule.isEmpty()) return@withContext null

        // Try to find the program currently airing
        val active = schedule.firstOrNull { it.isCurrentlyAir() }
        if (active != null) return@withContext active

        // If outside exact UTC window or on yesterday's feed, pick the closest or first relevant program
        schedule.firstOrNull()
    }

    suspend fun getProgramsForCategory(
        categoryType: String,
        channels: List<IptvChannel>,
        limit: Int = 40,
    ): List<TvProgram> = withContext(Dispatchers.IO) {
        val results = mutableListOf<TvProgram>()
        // Sample channels from the list to populate programs
        val targetChannels = channels.take(25)

        for (channel in targetChannels) {
            val schedule = getScheduleForChannel(channel)
            val filtered = schedule.filter { program ->
                when (categoryType) {
                    "movies" -> program.isMovie
                    "series" -> program.isSeries
                    "shows" -> program.isShow
                    else -> true
                }
            }
            results.addAll(filtered)
            if (results.size >= limit) break
        }
        results.distinctBy { it.title.lowercase() }.take(limit)
    }

    private fun resolveChannelId(channel: IptvChannel): String? {
        val normalized = normalizeName(channel.name)
        if (normalized.isBlank()) return null
        channelIdCache[normalized]?.let { return it }

        val request = Request.Builder()
            .url("$BASE_URL/channels/search/${android.net.Uri.encode(normalized)}")
            .header("X-API-Key", API_KEY)
            .header("User-Agent", "AirFlix-Android")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val json = JSONObject(response.body?.string().orEmpty())
                val data = json.optJSONArray("data") ?: return null
                if (data.length() == 0) return null

                var bestMatch: String? = null
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val country = obj.optString("country")
                    val name = obj.optString("name")

                    if (country.equals(channel.country, ignoreCase = true) ||
                        country.equals(countryCode(channel.country), ignoreCase = true)) {
                        bestMatch = id
                        break
                    }
                    if (bestMatch == null) {
                        bestMatch = id
                    }
                }
                if (bestMatch != null) {
                    channelIdCache[normalized] = bestMatch
                }
                bestMatch
            }
        }.getOrNull()
    }

    private fun fetchChannelSchedule(channelId: String, channel: IptvChannel): List<TvProgram> {
        // Try today, then fallback to yesterday
        var programs = fetchScheduleByDate(channelId, "today", channel)
        if (programs.isEmpty()) {
            programs = fetchScheduleByDate(channelId, "yesterday", channel)
        }
        return programs
    }

    private fun fetchScheduleByDate(channelId: String, dateParam: String, channel: IptvChannel): List<TvProgram> {
        val request = Request.Builder()
            .url("$BASE_URL/channels/$channelId/schedule/$dateParam")
            .header("X-API-Key", API_KEY)
            .header("User-Agent", "AirFlix-Android")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val json = JSONObject(response.body?.string().orEmpty())
                val data = json.optJSONArray("data") ?: return emptyList()
                val list = mutableListOf<TvProgram>()
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val title = obj.optString("title")
                    if (title.isBlank()) continue
                    val subtitle = obj.optString("sub_title").takeIf { it.isNotBlank() }
                    val description = obj.optString("description")
                    val image = obj.optString("image").takeIf { it.isNotBlank() }
                    val start = obj.optString("start")
                    val stop = obj.optString("stop")
                    val catArray = obj.optJSONArray("category")
                    val categories = mutableListOf<String>()
                    if (catArray != null) {
                        for (c in 0 until catArray.length()) {
                            categories.add(catArray.optString(c))
                        }
                    }

                    list.add(
                        TvProgram(
                            id = id,
                            channelId = channelId,
                            channelName = channel.name,
                            channelCountry = channel.country,
                            title = title,
                            subtitle = subtitle,
                            description = description,
                            categories = categories,
                            image = image,
                            startUtc = start,
                            stopUtc = stop,
                            streamChannel = channel,
                        )
                    )
                }
                list
            }
        }.getOrDefault(emptyList())
    }

    private fun normalizeName(raw: String): String {
        return raw.replace(Regex("(?i)\\b(HD|FHD|UHD|4K|1080p|720p|576p|TV|Channel|Live)\\b"), "")
            .replace(Regex("\\[.*?]"), "")
            .replace(Regex("\\(.*?\\)"), "")
            .trim()
    }

    private fun countryCode(country: String): String {
        return when (country.lowercase(Locale.ROOT)) {
            "india" -> "IN"
            "united states" -> "US"
            "united kingdom" -> "GB"
            "canada" -> "CA"
            "australia" -> "AU"
            "germany" -> "DE"
            "france" -> "FR"
            "spain" -> "ES"
            "italy" -> "IT"
            "japan" -> "JP"
            "brazil" -> "BR"
            "pakistan" -> "PK"
            else -> country
        }
    }

    companion object {
        private const val BASE_URL = "https://api.tvschedule.org/v1"
        private const val API_KEY = "tvs_live_60be577f8b56c690f3fbebccd86e8373"
    }
}
