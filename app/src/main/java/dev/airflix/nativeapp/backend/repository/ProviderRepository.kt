package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

data class ProviderSource(
    val author: String,
    val url: String,
    val isDefault: Boolean = false,
)

data class ProviderExtension(
    val value: String,
    val displayName: String,
    val source: ProviderSource,
    val version: String,
    val icon: String = "",
    val type: String = "global",
    val disabled: Boolean = false,
    val installedAt: Long? = null,
    val lastUpdated: Long? = null,
)

data class ProviderModule(
    val value: String,
    val sourceAuthor: String,
    val version: String,
    val modules: Map<String, String>,
    val cachedAt: Long,
)

/**
 * Source and installed-provider storage for the original Airflix extension format.
 * Provider JavaScript is kept under files/provider-modules and metadata in preferences.
 */
class NativeProviderRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val filesRoot = File(appContext.filesDir, "provider-modules")
    private val lock = Any()
    private val operationLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        initializationMutex.withLock {
            synchronized(lock) {
                var sources = readSources()
                if (sources.isEmpty()) {
                    val migrated = migrateLegacyCustomSource()
                    sources = listOf(migrated ?: DEFAULT_SOURCE.copy(isDefault = true))
                }
                if (sources.none { it.author == DEFAULT_SOURCE.author }) {
                    sources = sources + DEFAULT_SOURCE.copy(isDefault = sources.none { it.isDefault })
                }
                if (sources.none { it.author == LEGACY_DEFAULT_SOURCE.author }) {
                    sources = sources + LEGACY_DEFAULT_SOURCE.copy(isDefault = false)
                }
                val legacyDefault = sources.firstOrNull {
                    it.author == LEGACY_DEFAULT_SOURCE.author &&
                        it.url == LEGACY_DEFAULT_SOURCE.url && it.isDefault
                }
                if (legacyDefault != null) {
                    sources = sources.map { it.copy(isDefault = it.author == DEFAULT_SOURCE.author) }
                }
                writeSources(sources)
            }
            if (prefs.getBoolean(KEY_INITIALIZED, false)) {
                val previousBundle = installedProviders().firstOrNull {
                    it.value == BUILTIN_PROVIDER_VALUE && it.source.author == LEGACY_DEFAULT_SOURCE.author && it.source.url == LEGACY_DEFAULT_SOURCE.url
                }
                if (previousBundle?.version != RETIRED_BUNDLE_VERSION) return@withLock
            }
            installBundledAirflix()
            check(prefs.edit().putBoolean(KEY_INITIALIZED, true).commit()) { "Could not save provider setup." }
        }
    }

    /** Install the Airflix provider bundled with the APK without requiring a network connection. */
    suspend fun installBundledAirflix(): ProviderExtension = withContext(Dispatchers.IO) {
        val source = synchronized(lock) {
            readSources().firstOrNull { it.author == LEGACY_DEFAULT_SOURCE.author }
                ?: LEGACY_DEFAULT_SOURCE.copy(isDefault = false).also { writeSources(readSources() + it) }
        }
        val manifest = appContext.assets.open("builtin-airflix/manifest.json").bufferedReader().use { it.readText() }
        val entries = JSONArray(manifest)
        val bundled = (0 until entries.length()).asSequence()
            .mapNotNull { entries.optJSONObject(it)?.let { item -> parseProvider(item, source) } }
            .firstOrNull { it.value == BUILTIN_PROVIDER_VALUE }
            ?: error("Bundled Airflix provider metadata is missing.")

        val existing = installedProviders().firstOrNull { it.value == bundled.value && it.source.author == source.author }
        if (existing?.version == bundled.version && getProviderModule(bundled.value, source.author) != null) return@withContext existing

        val moduleSources = (REQUIRED_MODULES + OPTIONAL_MODULES).mapNotNull { name ->
            val body = runCatching {
                appContext.assets.open("builtin-airflix/$name.js").bufferedReader().use { it.readText() }
            }.getOrNull()
            if (body == null && name in REQUIRED_MODULES) error("Bundled Airflix module '$name.js' is missing.")
            body?.let { name to it }
        }.toMap()
        persistModuleSet(bundled, moduleSources)
    }

    fun sources(): List<ProviderSource> = synchronized(lock) { readSources() }

    fun defaultSource(): ProviderSource = synchronized(lock) {
        readSources().firstOrNull { it.isDefault } ?: readSources().firstOrNull()
        ?: DEFAULT_SOURCE.copy(isDefault = true)
    }

    fun installedProviders(): List<ProviderExtension> = synchronized(lock) { readInstalled() }

    suspend fun providers(source: ProviderSource = defaultSource(), force: Boolean = false): List<ProviderExtension> =
        fetchManifest(source, force)

    fun isInstalled(value: String, sourceAuthor: String? = null): Boolean =
        installedProviders().any { it.value == value && (sourceAuthor == null || it.source.author == sourceAuthor) }

    /** Add a GitHub or raw.githubusercontent.com source using the same normalization as the JS app. */
    fun addSource(value: String, makeDefault: Boolean = false): ProviderSource {
        val source = normalizeSource(value)
        synchronized(lock) {
            val current = readSources().toMutableList()
            val index = current.indexOfFirst { it.author == source.author }
            if (index >= 0) current[index] = source.copy(isDefault = makeDefault || current[index].isDefault)
            else current.add(source.copy(isDefault = makeDefault || current.isEmpty()))
            writeSources(current.map { it.copy(isDefault = if (makeDefault) it.author == source.author else it.isDefault) })
        }
        return defaultSource().let { if (makeDefault) it else sources().first { it.author == source.author } }
    }

    fun setDefaultSource(author: String) {
        synchronized(lock) {
            val current = readSources()
            require(current.any { it.author == author }) { "Provider source not found: $author" }
            writeSources(current.map { it.copy(isDefault = it.author == author) })
        }
    }

    fun removeSource(author: String) {
        synchronized(lock) {
            val remaining = readSources().filterNot { it.author == author }
            writeSources(if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
                remaining.mapIndexed { index, source -> source.copy(isDefault = index == 0) }
            } else remaining)
        }
    }

    /** Return a cached manifest while fresh, and fall back to cached data if refresh fails. */
    suspend fun fetchManifest(source: ProviderSource = defaultSource(), force: Boolean = false): List<ProviderExtension> {
        val cacheKey = cacheKey(source.url)
        val cache = synchronized(lock) {
            prefs.getString(cacheKey, null)?.let(::parseManifestCache)
        }
        if (!force && cache != null && System.currentTimeMillis() - cache.first < MANIFEST_TTL_MS) {
            return markInstalled(cache.second)
        }

        return try {
            val manifestUrl = "${source.url.trimEnd('/')}/manifest.json"
            val body = try {
                fetchText(manifestUrl, MAX_MANIFEST_BYTES)
            } catch (primary: Exception) {
                val fallback = getFallbackSourceUrl(source.url)
                if (fallback == null) throw primary
                try {
                    fetchText("${fallback.trimEnd('/')}/manifest.json", MAX_MANIFEST_BYTES)
                } catch (fallbackFailure: Exception) {
                    fallbackFailure.addSuppressed(primary)
                    throw fallbackFailure
                }
            }
            val array = JSONArray(body)
            val providers = (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { parseProvider(it, source) }
            }
            require(providers.isNotEmpty() || array.length() == 0) { "Provider manifest contains no valid entries." }
            synchronized(lock) {
                prefs.edit().putString(cacheKey, manifestCacheJson(System.currentTimeMillis(), source, providers).toString()).commit()
            }
            markInstalled(providers)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (cache != null) return markInstalled(cache.second)
            if (source.url != DEFAULT_SOURCE.url) throw failure
            val bundled = withContext(Dispatchers.IO) {
                val entries = appContext.assets.open("builtin-airflix/manifest.json").bufferedReader().use { JSONArray(it.readText()) }
                (0 until entries.length()).mapNotNull { parseProvider(entries.getJSONObject(it), source) }
            }
            markInstalled(bundled)
        }
    }

    suspend fun installProvider(provider: ProviderExtension): ProviderExtension {
        if (provider.value == BUILTIN_PROVIDER_VALUE && provider.source.url in setOf(DEFAULT_SOURCE.url, LEGACY_DEFAULT_SOURCE.url)) {
            val bundledVersion = withContext(Dispatchers.IO) {
                appContext.assets.open("builtin-airflix/manifest.json").bufferedReader().use { reader ->
                    val manifest = JSONArray(reader.readText())
                    (0 until manifest.length()).map { manifest.getJSONObject(it) }.first { it.getString("value") == BUILTIN_PROVIDER_VALUE }.getString("version")
                }
            }
            if (provider.version == bundledVersion || provider.version == RETIRED_BUNDLE_VERSION) return installBundledAirflix()
        }
        return installProviderInternal(provider, allowDisabled = false)
    }

    suspend fun install(provider: ProviderExtension): ProviderExtension = installProvider(provider)

    suspend fun updateProvider(provider: ProviderExtension): ProviderExtension =
        installProviderInternal(provider, allowDisabled = false)

    suspend fun installProvider(value: String, source: ProviderSource = defaultSource()): ProviderExtension {
        val provider = fetchManifest(source).firstOrNull { it.value == value }
            ?: throw IllegalArgumentException("Provider '$value' was not found in ${source.author}'s manifest.")
        return installProvider(provider)
    }

    fun removeProvider(value: String, sourceAuthor: String? = null) {
        val toRemove = synchronized(lock) {
            val installed = readInstalled()
            val removed = installed.filter { it.value == value && (sourceAuthor == null || it.source.author == sourceAuthor) }
            val remaining = installed.filterNot { it.value == value && (sourceAuthor == null || it.source.author == sourceAuthor) }
            check(writeInstalled(remaining)) { "Could not save provider removal" }
            removed
        }
        toRemove.forEach { providerDirectory(it).deleteRecursively() }
    }

    fun removeProvider(provider: ProviderExtension) = removeProvider(provider.value, provider.source.author)

    suspend fun remove(provider: ProviderExtension) {
        operationLocks.getOrPut(providerDirectory(provider).absolutePath) { Mutex() }.withLock {
            removeProvider(provider.value, provider.source.author)
        }
    }

    fun getProviderModule(value: String, sourceAuthor: String? = null): ProviderModule? {
        val installed = installedProviders().filter { it.value == value && (sourceAuthor == null || it.source.author == sourceAuthor) }
        val provider = installed.maxByOrNull { it.lastUpdated ?: it.installedAt ?: 0L } ?: return null
        val directory = providerDirectory(provider)
        val moduleNames = REQUIRED_MODULES + OPTIONAL_MODULES
        val modules = moduleNames.mapNotNull { name ->
            val file = File(directory, "$name.js")
            if (!file.isFile) null else name to runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        }.filter { it.second != null }.associate { it.first to it.second!! }
        if (REQUIRED_MODULES.any { it !in modules }) return null
        return ProviderModule(provider.value, provider.source.author, provider.version, modules, directory.lastModified())
    }

    suspend fun module(provider: ProviderExtension, value: String): String? = withContext(Dispatchers.IO) {
        getProviderModule(provider.value, provider.source.author)?.modules?.get(value)
    }

    private suspend fun installProviderInternal(provider: ProviderExtension, allowDisabled: Boolean): ProviderExtension {
        validateProvider(provider, allowDisabled)
        val modules = buildMap {
            for (name in REQUIRED_MODULES) {
                val body = downloadModule(provider, name)
                require(body.isNotBlank()) { "Provider module '$name.js' is empty." }
                put(name, body)
            }
            try {
                val body = downloadModule(provider, "episodes")
                if (body.isNotBlank()) put("episodes", body)
            } catch (_: Exception) {
                // Episodes are optional in the legacy module format.
            }
        }
        return persistModuleSet(provider, modules)
    }

    private suspend fun persistModuleSet(provider: ProviderExtension, modules: Map<String, String>): ProviderExtension {
        validateProvider(provider, allowDisabled = true)
        val target = providerDirectory(provider)
        val parent = target.parentFile ?: error("Invalid provider path")
        val key = target.absolutePath
        return operationLocks.getOrPut(key) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
            if (!parent.exists() && !parent.mkdirs()) error("Could not create provider module directory")
            val staging = File(parent, ".install-${UUID.randomUUID()}")
            val backup = File(parent, ".previous-${UUID.randomUUID()}")
            try {
                if (!staging.mkdirs()) error("Could not create temporary provider directory")
                for ((name, body) in modules) {
                    require(name in REQUIRED_MODULES || name in OPTIONAL_MODULES) { "Unsupported provider module '$name'." }
                    require(body.isNotBlank()) { "Provider module '$name.js' is empty." }
                    File(staging, "$name.js").writeText(body, Charsets.UTF_8)
                }

                val previous = synchronized(lock) {
                    readInstalled().firstOrNull { it.value == provider.value && it.source.author == provider.source.author }
                }
                val installed = provider.copy(
                    installedAt = previous?.installedAt ?: System.currentTimeMillis(),
                    lastUpdated = System.currentTimeMillis(),
                )

                val movedPrevious = target.exists() && target.renameTo(backup)
                if (target.exists() && !movedPrevious) error("Could not prepare the current provider version for update")
                if (!staging.renameTo(target)) {
                    if (movedPrevious) backup.renameTo(target)
                    error("Could not save provider modules")
                }

                try {
                    synchronized(lock) {
                        val providers = readInstalled().toMutableList()
                        val index = providers.indexOfFirst { it.value == provider.value && it.source.author == provider.source.author }
                        if (index >= 0) providers[index] = installed else providers.add(installed)
                        check(writeInstalled(providers)) { "Could not save installed provider information" }
                    }
                } catch (failure: Exception) {
                    target.deleteRecursively()
                    if (movedPrevious) backup.renameTo(target)
                    throw failure
                }
                backup.deleteRecursively()
            } finally {
                staging.deleteRecursively()
                if (backup.exists() && !target.exists()) backup.renameTo(target)
                if (backup.exists() && target.exists()) backup.deleteRecursively()
            }
            }
            synchronized(lock) {
                readInstalled().first { it.value == provider.value && it.source.author == provider.source.author }
            }
        }
    }

    private suspend fun downloadModule(provider: ProviderExtension, module: String): String {
        val url = "${provider.source.url.trimEnd('/')}/dist/${provider.value}/$module.js"
        try {
            return fetchText(url, MAX_MODULE_BYTES)
        } catch (primary: Exception) {
            val fallback = getFallbackSourceUrl(provider.source.url)
            if (fallback == null || fallback == provider.source.url.trimEnd('/')) throw primary
            return try {
                fetchText("${fallback.trimEnd('/')}/dist/${provider.value}/$module.js", MAX_MODULE_BYTES)
            } catch (fallbackFailure: Exception) {
                fallbackFailure.addSuppressed(primary)
                throw fallbackFailure
            }
        }
    }

    private fun validateProvider(provider: ProviderExtension, allowDisabled: Boolean) {
        require(provider.value.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,119}"))) { "Provider ID contains unsupported characters." }
        require(provider.source.url.startsWith("https://")) { "Provider sources must use HTTPS." }
        require(provider.displayName.isNotBlank()) { "Provider name is missing." }
        require(provider.version.isNotBlank()) { "Provider version is missing." }
        if (!allowDisabled) require(!provider.disabled) { "This provider is disabled in its manifest." }
    }

    private fun markInstalled(providers: List<ProviderExtension>): List<ProviderExtension> {
        val installed = installedProviders()
        return providers.map { provider ->
            installed.firstOrNull { it.value == provider.value && it.source.author == provider.source.author }
                ?.let { current ->
                    if (provider.value == BUILTIN_PROVIDER_VALUE && provider.source.url == LEGACY_DEFAULT_SOURCE.url &&
                        provider.version == RETIRED_BUNDLE_VERSION && current.version != RETIRED_BUNDLE_VERSION) current
                    else provider.copy(installedAt = current.installedAt, lastUpdated = current.lastUpdated)
                } ?: provider
        }
    }

    private fun parseProvider(json: JSONObject, source: ProviderSource): ProviderExtension? {
        val value = json.optString("value").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val name = json.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val version = json.optString("version", "1").takeIf { it.isNotBlank() && it != "null" } ?: "1"
        return ProviderExtension(
            value = value,
            displayName = name,
            source = source,
            version = version,
            icon = json.optString("icon").takeUnless { it == "null" } ?: "",
            type = json.optString("type", "global").takeUnless { it == "null" } ?: "global",
            disabled = json.optBoolean("disabled", false),
        )
    }

    private fun parseManifestCache(serialized: String): Pair<Long, List<ProviderExtension>>? = runCatching {
        val json = JSONObject(serialized)
        val source = parseSource(json.getJSONObject("source"))
        val entries = json.getJSONArray("providers")
        val providers = (0 until entries.length()).mapNotNull { entries.optJSONObject(it)?.let { item -> parseProvider(item, source) } }
        json.getLong("fetchedAt") to providers
    }.getOrNull()

    private fun manifestCacheJson(fetchedAt: Long, source: ProviderSource, providers: List<ProviderExtension>): JSONObject {
        return JSONObject().put("fetchedAt", fetchedAt).put("source", sourceJson(source)).put("providers", JSONArray().apply {
            providers.forEach { provider -> put(providerJson(provider)) }
        })
    }

    private fun providerJson(provider: ProviderExtension): JSONObject = JSONObject()
        .put("value", provider.value)
        .put("display_name", provider.displayName)
        .put("version", provider.version)
        .put("icon", provider.icon)
        .put("type", provider.type)
        .put("disabled", provider.disabled)
        .put("source", sourceJson(provider.source))
        .put("installedAt", provider.installedAt ?: JSONObject.NULL)
        .put("lastUpdated", provider.lastUpdated ?: JSONObject.NULL)

    private fun parseInstalled(serialized: String): List<ProviderExtension> = runCatching {
        val items = JSONArray(serialized)
        (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val sourceJson = item.optJSONObject("source") ?: return@mapNotNull null
            val source = parseSource(sourceJson)
            parseProvider(item, source)?.copy(
                installedAt = item.optLong("installedAt").takeIf { it > 0 },
                lastUpdated = item.optLong("lastUpdated").takeIf { it > 0 },
            )
        }
    }.getOrDefault(emptyList())

    private fun readInstalled(): List<ProviderExtension> = parseInstalled(prefs.getString(KEY_INSTALLED, "[]") ?: "[]")

    private fun writeInstalled(providers: List<ProviderExtension>): Boolean = prefs.edit().putString(
        KEY_INSTALLED,
        JSONArray().apply { providers.forEach { put(providerJson(it)) } }.toString(),
    ).commit()

    private fun readSources(): List<ProviderSource> = runCatching {
        val array = JSONArray(prefs.getString(KEY_SOURCES, "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::parseSource) }
    }.getOrDefault(emptyList())

    private fun writeSources(sources: List<ProviderSource>) {
        val normalized = when {
            sources.isEmpty() -> emptyList()
            sources.none { it.isDefault } -> sources.mapIndexed { index, source -> source.copy(isDefault = index == 0) }
            else -> sources
        }
        check(prefs.edit().putString(KEY_SOURCES, JSONArray().apply { normalized.forEach { put(sourceJson(it)) } }.toString()).commit()) {
            "Could not save provider sources."
        }
    }

    private fun sourceJson(source: ProviderSource) = JSONObject()
        .put("author", source.author)
        .put("url", source.url)
        .put("isDefault", source.isDefault)

    private fun parseSource(json: JSONObject) = ProviderSource(
        author = json.optString("author", "unknown").ifBlank { "unknown" },
        url = json.optString("url", DEFAULT_SOURCE.url).trimEnd('/'),
        isDefault = json.optBoolean("isDefault", false),
    )

    private fun migrateLegacyCustomSource(): ProviderSource? {
        // Earlier Kotlin builds and legacy JS preferences used these names. MMKV data from
        // the React Native package is isolated from this APK and cannot be read here.
        val legacyPrefs = listOf("provider-settings", "provider-manager", "stream-providers")
            .map { appContext.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val sourceValue = legacyPrefs.asSequence().flatMap { preferences ->
            sequenceOf("customProviderBaseUrl", "providerSourceUrl", "providerSource", "sourceUrl")
                .mapNotNull { key -> preferences.getString(key, null)?.trim()?.takeIf(String::isNotEmpty) }
        }.firstOrNull() ?: return null
        return runCatching { normalizeSource(sourceValue).copy(isDefault = true) }.getOrNull()
    }

    private fun normalizeSource(value: String): ProviderSource {
        val input = value.trim().removeSuffix("/")
        require(input.isNotBlank()) { "Provider source is required." }
        val isUrl = input.startsWith("https://", true) || input.startsWith("http://", true)
        if (!isUrl) {
            val author = input.removePrefix("@").trim()
            require(author.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid GitHub author name." }
            return ProviderSource(author, "https://raw.githubusercontent.com/$author/$DEFAULT_REPO/refs/heads/main")
        }
        val uri = URL(input)
        require(uri.protocol in setOf("http", "https") && uri.userInfo == null && uri.query == null && uri.ref == null) {
            "Provider sources must be GitHub or raw.githubusercontent.com URLs."
        }
        val segments = uri.path.split('/').filter(String::isNotBlank)
        val parsed = when (uri.host.lowercase()) {
            "raw.githubusercontent.com" -> {
                require(segments.size >= 3) { "Use a raw GitHub source URL with owner and repository." }
                val branch = if (segments.getOrNull(2) == "refs" && segments.getOrNull(3) == "heads" && segments.size > 4) {
                    segments.drop(4).joinToString("/")
                } else segments.drop(2).joinToString("/")
                Triple(segments[0], segments[1], branch.ifBlank { "main" })
            }
            "github.com" -> {
                require(segments.size >= 1) { "Use a GitHub owner or repository URL." }
                val owner = segments[0]
                val repository = segments.getOrNull(1) ?: DEFAULT_REPO
                val branch = if (segments.getOrNull(2) == "tree" && segments.size > 3) segments.drop(3).joinToString("/") else "main"
                Triple(owner, repository.removeSuffix(".git"), branch)
            }
            else -> throw IllegalArgumentException("Only github.com or raw.githubusercontent.com sources are supported.")
        }
        val (author, repository, branch) = parsed
        require(author.matches(Regex("[A-Za-z0-9._-]+")) && repository.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid GitHub source." }
        return ProviderSource(author, "https://raw.githubusercontent.com/$author/$repository/refs/heads/$branch")
    }

    private fun providerDirectory(provider: ProviderExtension): File {
        val sourceHash = sha256("${provider.source.author}|${provider.source.url}").take(20)
        return File(File(filesRoot, sourceHash), safePathSegment(provider.value))
    }

    private fun safePathSegment(value: String): String = value.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun cacheKey(author: String): String = "manifest_${sha256(author).take(24)}"

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun getFallbackSourceUrl(sourceUrl: String): String? = runCatching {
        val uri = URL(sourceUrl)
        val segments = uri.path.split('/').filter(String::isNotBlank)
        if (uri.host != "raw.githubusercontent.com" || segments.size < 3) return@runCatching null
        val (owner, repository) = segments
        val branch = if (segments.getOrNull(2) == "refs" && segments.getOrNull(3) == "heads" && segments.size > 4) {
            segments.drop(4).joinToString("/")
        } else segments.drop(2).joinToString("/")
        "https://cdn.jsdelivr.net/gh/$owner/$repository@$branch"
    }.getOrNull()

    private suspend fun fetchText(address: String, maxBytes: Int): String = withContext(Dispatchers.IO) {
        var current = URL(address)
        repeat(MAX_REDIRECTS + 1) { attempt ->
            require(current.protocol == "https" && current.host.isNotBlank() && current.userInfo == null) { "Use an HTTPS URL." }
            val connection = current.openConnection() as? HttpsURLConnection
                ?: throw IllegalArgumentException("Provider source must use HTTPS.")
            try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    require(attempt < MAX_REDIRECTS) { "Too many redirects." }
                    val location = connection.getHeaderField("Location") ?: error("Redirect did not include a destination.")
                    current = URL(current, location)
                    require(current.protocol == "https" && current.userInfo == null) { "Provider source redirected to an unsafe URL." }
                    return@repeat
                }
                if (status !in 200..299) throw IOException("Server returned HTTP $status for ${current.host}.")
                val output = java.io.ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= maxBytes) { "Response too large." }
                        output.write(buffer, 0, count)
                    }
                }
                return@withContext output.toString("UTF-8")
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Could not fetch $address.")
    }

    companion object {
        private val initializationMutex = Mutex()
        private const val PREFS_NAME = "provider-repository"
        private const val KEY_INITIALIZED = "initialized"
        private const val KEY_SOURCES = "providerSources"
        private const val KEY_INSTALLED = "installedProviders"
        private const val MANIFEST_TTL_MS = 24L * 60 * 60 * 1000
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_MANIFEST_BYTES = 2_000_000
        private const val MAX_MODULE_BYTES = 10_000_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val REQUIRED_MODULES = listOf("posts", "meta", "stream", "catalog")
        private val OPTIONAL_MODULES = listOf("episodes")
        private const val DEFAULT_REPO = "airflix-providers"
        private const val RETIRED_BUNDLE_VERSION = "2.27"
        private const val BUILTIN_PROVIDER_VALUE = "airflix"
        val DEFAULT_SOURCE = ProviderSource(
            author = "Zenda-Cross",
            url = "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main",
        )
        private val LEGACY_DEFAULT_SOURCE = ProviderSource(
            author = "d0x-dev",
            url = "https://raw.githubusercontent.com/d0x-dev/airflix-providers/refs/heads/main",
        )
    }
}
