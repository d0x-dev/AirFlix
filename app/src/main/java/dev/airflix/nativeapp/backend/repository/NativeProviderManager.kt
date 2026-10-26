package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Provider API corresponding to the original AirFlix provider manager. */
internal class NativeProviderManager(
    context: Context,
    val repository: NativeProviderRepository,
    private val runtime: ProviderRuntime,
) {
    private val statePrefs = context.applicationContext.getSharedPreferences("provider-runtime-state", Context.MODE_PRIVATE)

    suspend fun initialize() {
        repository.initialize()
    }

    suspend fun getCatalog(provider: ProviderExtension): List<Map<String, Any?>> {
        val code = module(provider, "catalog") ?: return emptyList()
        val result = call(provider, code, null, emptyMap()) as? Map<*, *> ?: return emptyList()
        return (result["catalog"] as? List<*>)?.mapNotNull { it.asProviderObject() }.orEmpty()
    }

    suspend fun getGenres(provider: ProviderExtension): List<Map<String, Any?>> {
        val code = module(provider, "catalog") ?: return emptyList()
        val result = call(provider, code, null, emptyMap()) as? Map<*, *> ?: return emptyList()
        return (result["genres"] as? List<*>)?.mapNotNull { it.asProviderObject() }.orEmpty()
    }

    suspend fun getPosts(provider: ProviderExtension, filter: String = "", page: Int = 1): List<Map<String, Any?>> =
        callArray(provider, "posts", "getPosts", mapOf("filter" to filter, "page" to page, "providerValue" to provider.value))

    suspend fun getSearchPosts(provider: ProviderExtension, query: String, page: Int = 1): List<Map<String, Any?>> =
        callArray(provider, "posts", "getSearchPosts", mapOf("searchQuery" to query, "page" to page, "providerValue" to provider.value))

    suspend fun getMeta(provider: ProviderExtension, link: String): Map<String, Any?> {
        val code = module(provider, "meta") ?: error("No metadata module is installed for ${provider.displayName}.")
        return call(provider, code, "getMeta", mapOf("link" to link, "provider" to provider.value)).asProviderObject()
            ?: error("${provider.displayName} returned invalid metadata.")
    }

    suspend fun getEpisodes(provider: ProviderExtension, url: String): List<Map<String, Any?>> =
        callArray(provider, "episodes", "getEpisodes", mapOf("url" to url))

    suspend fun getStreams(provider: ProviderExtension, link: String, type: String = "movie"): List<Map<String, Any?>> {
        val key = "provider:${provider.source.url}:${provider.value}"
        return callArray(provider, "stream", "getStream", mapOf("link" to link, "type" to type))
            .map { stream ->
                val streamUrl = stream["link"]?.toString().orEmpty()
                val headers = stream["headers"] as? Map<*, *>
                val hasCookieHeader = headers?.keys?.any { it.toString().equals("cookie", ignoreCase = true) } == true
                if (streamUrl.isBlank() || hasCookieHeader) stream
                else {
                    val cookies = runCatching { ProviderHttp.cookieHeader(key, streamUrl) }.getOrDefault("")
                    if (cookies.isBlank()) stream
                    else stream + ("headers" to (headers.orEmpty().entries.associate { it.key.toString() to it.value.toString() } + ("Cookie" to cookies)))
                }
            }
    }

    suspend fun testProvider(provider: ProviderExtension, onProgress: (String) -> Unit): String {
        onProgress("Checking catalogs")
        val catalog = getCatalog(provider).firstOrNull() ?: error("Provider returned no catalogs.")
        onProgress("Checking titles")
        val posts = (1..5).flatMap { page ->
            onProgress("Checking titles · page $page of 5")
            getPosts(provider, catalog["filter"]?.toString().orEmpty(), page)
        }.distinctBy { it["link"]?.toString().orEmpty() }
        check(posts.isNotEmpty()) { "Provider returned no titles." }
        var selectedTitle = ""
        var playableLink = ""
        var playableType = "movie"
        var lastFailure = "Titles had no playable links or episodes."
        onProgress("Finding a playable title")
        for (post in posts.take(60)) {
            val titleLink = post["link"]?.toString().orEmpty()
            if (titleLink.isBlank()) continue
            try {
                val metadata = getMeta(provider, titleLink)
                val title = metadata["title"]?.toString().orEmpty().ifBlank {
                    post["title"]?.toString().orEmpty().ifBlank { "Provider title" }
                }
                val links = (metadata["linkList"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
                val episodeSeasons = links.filter { !it["episodesLink"]?.toString().isNullOrBlank() }
                if (episodeSeasons.isNotEmpty()) {
                    onProgress("Checking episodes · $title")
                    var episode: Map<String, Any?>? = null
                    for (season in episodeSeasons) {
                        try {
                            episode = getEpisodes(provider, season["episodesLink"].toString())
                                .firstOrNull { !it["link"]?.toString().isNullOrBlank() }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (failure: Exception) {
                            lastFailure = failure.localizedMessage ?: "Could not load episodes for '$title'."
                        }
                        if (episode != null) break
                    }
                    if (episode != null) {
                        selectedTitle = episode["title"]?.toString().orEmpty().ifBlank { title }
                        playableLink = episode["link"].toString()
                        playableType = "series"
                        break
                    }
                }
                val direct = links.asSequence()
                    .flatMap { (it["directLinks"] as? List<*>).orEmpty().asSequence() }
                    .mapNotNull { it as? Map<*, *> }
                    .firstOrNull { !it["link"]?.toString().isNullOrBlank() }
                if (direct != null) {
                    selectedTitle = title
                    playableLink = direct["link"].toString()
                    playableType = direct["type"]?.toString().orEmpty().ifBlank {
                        metadata["type"]?.toString().orEmpty().ifBlank { "movie" }
                    }
                    break
                }
                lastFailure = "No playable source in '$title'."
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                lastFailure = failure.localizedMessage ?: "Could not inspect provider title."
            }
        }
        check(playableLink.isNotBlank()) { "No playable sample found in ${posts.size} titles. $lastFailure" }
        onProgress("Extracting streams")
        val streams = getStreams(provider, playableLink, playableType)
        check(streams.isNotEmpty()) { "Stream extraction returned no streams for '$selectedTitle'." }
        return "Passed all checks · ${streams.size} stream${if (streams.size == 1) "" else "s"} found for $selectedTitle."
    }

    suspend fun install(provider: ProviderExtension): ProviderExtension = repository.installProvider(provider)

    suspend fun uninstall(provider: ProviderExtension) = repository.remove(provider)

    private suspend fun callArray(
        provider: ProviderExtension,
        moduleName: String,
        function: String,
        args: Map<String, Any?>,
    ): List<Map<String, Any?>> {
        val code = module(provider, moduleName)
            ?: error("${provider.displayName} does not have a $moduleName module installed.")
        val result = call(provider, code, function, args)
        val rows = result as? List<*> ?: error("${provider.displayName} returned an invalid $function result.")
        return rows.mapNotNull { it.asProviderObject() }
    }

    private suspend fun call(
        provider: ProviderExtension,
        code: String,
        function: String?,
        args: Map<String, Any?>,
    ): Any? {
        val key = "provider:${provider.source.url}:${provider.value}"
        val state = statePrefs.getString(key, null)?.let { raw ->
            runCatching { JSONObject(raw).toProviderMap() }.getOrNull()
        }.orEmpty()
        val result = try {
            runtime.invoke(
                moduleCode = code,
                providerValue = provider.value,
                exportName = function,
                args = args + ("commonHeaders" to commonHeaders),
                state = state,
                sessionKey = key,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            throw IllegalStateException("${provider.displayName} failed: ${failure.localizedMessage ?: "Provider execution error"}", failure)
        }
        statePrefs.edit().putString(key, JSONObject(result.state).toString()).apply()
        return result.value
    }

    private suspend fun module(provider: ProviderExtension, name: String): String? = repository.module(provider, name)

    private fun stateKey(value: String) = "provider:$value"

    companion object {
        private val commonHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            "Accept-Language" to "en-US,en;q=0.9",
        )
    }
}

private fun Any?.asProviderObject(): Map<String, Any?>? = when (this) {
    is Map<*, *> -> entries.associate { it.key.toString() to it.value }
    is JSONObject -> toProviderMap()
    else -> null
}

private fun JSONObject.toProviderMap(): Map<String, Any?> = buildMap {
    val iterator = keys()
    while (iterator.hasNext()) {
        val key = iterator.next()
        val value = opt(key)
        put(key, if (value === JSONObject.NULL) null else value)
    }
}
