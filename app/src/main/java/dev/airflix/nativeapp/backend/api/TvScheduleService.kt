package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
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
    val isFilm: Boolean = false,
    val isEpisode: Boolean = false,
) {
    val isMovie: Boolean
        get() = isFilm || categories.any {
            it.contains("movie", true) || it.contains("film", true) || it.contains("cinema", true)
        }

    val isSeries: Boolean
        get() = isEpisode || categories.any {
            it.contains("series", true) || it.contains("episode", true) || it.contains("drama", true) || it.contains("soap", true)
        } || description.contains(Regex("(?i)S\\d{2}\\s*E\\d{2}"))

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

internal data class TvDirectoryChannel(
    val id: String,
    val name: String,
    val country: String,
    val categories: List<String>,
)

internal class TvScheduleService(context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val scheduleCache = ConcurrentHashMap<String, List<TvProgram>>()
    private val countryChannelsCache = ConcurrentHashMap<String, List<TvDirectoryChannel>>()
    private val channelIdCache = ConcurrentHashMap<String, String>()
    private val cacheDir = File(context.applicationContext.cacheDir, "tvschedule").apply { mkdirs() }

    suspend fun getScheduleForChannel(channel: IptvChannel): List<TvProgram> = withContext(Dispatchers.IO) {
        val cacheKey = "${channel.country}_${channel.name}"
        scheduleCache[cacheKey]?.let { return@withContext it }

        val channelId = resolveChannelId(channel) ?: return@withContext emptyList()
        val programs = fetchScheduleByDate(channelId, "yesterday", channel)
        if (programs.isNotEmpty()) {
            scheduleCache[cacheKey] = programs
        }
        programs
    }

    suspend fun getCurrentProgram(channel: IptvChannel): TvProgram? = withContext(Dispatchers.IO) {
        val schedule = getScheduleForChannel(channel)
        if (schedule.isEmpty()) return@withContext null

        val active = schedule.firstOrNull { it.isCurrentlyAir() }
        if (active != null) return@withContext active

        schedule.firstOrNull()
    }

    suspend fun getProgramsForCategory(
        categoryType: String,
        channels: List<IptvChannel>,
        countryName: String = "All countries",
        limit: Int = 60,
    ): List<TvProgram> = withContext(Dispatchers.IO) {
        val cc = countryCode(countryName).ifBlank {
            channels.firstOrNull()?.country?.let { countryCode(it) } ?: "IN"
        }

        // 1. Fetch directory channels for this country
        val dirChannels = getDirectoryChannels(cc)

        // 2. Filter directory channels matching this category
        val selectedDirChannels = when (categoryType) {
            "movies" -> dirChannels.filter { ch ->
                ch.categories.contains("movies") ||
                ch.name.contains(Regex("(?i)cinema|movie|film|cineplex|flix|goldmines|action|alankar|b4u|asianet"))
            }
            "series" -> dirChannels.filter { ch ->
                ch.categories.any { it in listOf("series", "drama", "entertainment") } ||
                ch.name.contains(Regex("(?i)series|drama|soap|colors|zee|sony|star|sab|plus|aakash"))
            }
            "shows" -> dirChannels.filter { ch ->
                ch.categories.any { it in listOf("news", "entertainment", "music", "lifestyle", "animation", "comedy", "talk") } ||
                ch.name.contains(Regex("(?i)news|show|talk|tv|music|today|live|aaj tak|abp"))
            }
            else -> dirChannels
        }.take(8)

        // 3. Fetch schedules concurrently in parallel
        val results = coroutineScope {
            selectedDirChannels.map { dirCh ->
                async {
                    val streamMatch = matchStreamChannel(dirCh.name, channels)
                    val programs = fetchScheduleByDate(
                        dirCh.id,
                        "yesterday",
                        streamMatch ?: IptvChannel(dirCh.name, "", dirCh.country, "", emptyMap())
                    )
                    programs.filter { program ->
                        when (categoryType) {
                            "movies" -> program.isMovie || dirCh.categories.contains("movies") || dirCh.name.contains(Regex("(?i)cinema|movie|film|cineplex|flix"))
                            "series" -> program.isSeries || dirCh.categories.contains("series") || dirCh.categories.contains("drama")
                            "shows" -> program.isShow || !program.isMovie
                            else -> true
                        }
                    }
                }
            }.awaitAll().flatten()
        }

        if (results.isNotEmpty()) {
            return@withContext results.distinctBy { it.title.lowercase() }.take(limit)
        }

        // 4. Fallback: filter iptv channels directly by name keywords
        val fallbackMatches = channels.filter { ch ->
            when (categoryType) {
                "movies" -> ch.name.contains(Regex("(?i)cinema|movie|film|cineplex|flix|goldmines"))
                "series" -> ch.name.contains(Regex("(?i)series|drama|colors|zee|sony|star|plus|life"))
                else -> true
            }
        }.take(6)

        val fallbackResults = coroutineScope {
            fallbackMatches.map { ch ->
                async {
                    getScheduleForChannel(ch)
                }
            }.awaitAll().flatten()
        }

        fallbackResults.distinctBy { it.title.lowercase() }.take(limit)
    }

    private fun getDirectoryChannels(countryCode: String): List<TvDirectoryChannel> {
        countryChannelsCache[countryCode]?.let { return it }

        val request = Request.Builder()
            .url("$BASE_URL/countries/$countryCode/channels")
            .header("X-API-Key", API_KEY)
            .header("User-Agent", "AirFlix-Android")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val json = JSONObject(response.body?.string().orEmpty())
                val data = json.optJSONArray("data") ?: return emptyList()
                val list = mutableListOf<TvDirectoryChannel>()
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    val country = obj.optString("country")
                    val catArr = obj.optJSONArray("categories")
                    val cats = mutableListOf<String>()
                    if (catArr != null) {
                        for (c in 0 until catArr.length()) {
                            cats.add(catArr.optString(c))
                        }
                    }
                    if (id.isNotBlank() && name.isNotBlank()) {
                        list.add(TvDirectoryChannel(id, name, country, cats))
                    }
                }
                if (list.isNotEmpty()) {
                    countryChannelsCache[countryCode] = list
                }
                list
            }
        }.getOrDefault(emptyList())
    }

    private fun matchStreamChannel(name: String, channels: List<IptvChannel>): IptvChannel? {
        val norm = normalizeName(name)
        return channels.firstOrNull {
            normalizeName(it.name).equals(norm, ignoreCase = true)
        } ?: channels.firstOrNull {
            it.name.contains(norm, ignoreCase = true) || norm.contains(normalizeName(it.name), ignoreCase = true)
        } ?: channels.firstOrNull()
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
                    val isFilm = obj.optJSONObject("film") != null
                    val isEpisode = obj.optJSONObject("episode") != null || obj.optString("episode_num").isNotBlank()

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
                            isFilm = isFilm,
                            isEpisode = isEpisode,
                        )
                    )
                }
                list
            }
        }.getOrDefault(emptyList())
    }

    private fun normalizeName(raw: String): String {
        return raw.replace(Regex("(?i)\\b(HD|FHD|UHD|4K|1080p|720p|576p|396p|1080i|Live)\\b"), "")
            .replace(Regex("\\[.*?]"), "")
            .replace(Regex("\\(.*?\\)"), "")
            .trim()
    }

    private fun countryCode(country: String): String {
        return when (country.lowercase(Locale.ROOT).trim()) {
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
            "all countries" -> "IN"
            else -> if (country.length == 2) country.uppercase(Locale.ROOT) else ""
        }
    }

    companion object {
        private const val BASE_URL = "https://api.tvschedule.org/v1"
        private const val API_KEY = "tvs_live_60be577f8b56c690f3fbebccd86e8373"
    }
}
