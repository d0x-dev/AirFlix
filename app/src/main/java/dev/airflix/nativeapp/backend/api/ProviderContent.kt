package dev.airflix.nativeapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class ProviderContentRef(
    val provider: ProviderExtension,
    val post: Map<String, Any?>,
) {
    val title: String get() = post["title"]?.toString()?.takeUnless { it == "null" }.orEmpty().ifBlank { "Untitled" }
    val link: String get() = post["link"]?.toString()?.takeUnless { it == "null" }.orEmpty()
    val image: String get() = post["image"]?.toString()?.takeUnless { it == "null" }.orEmpty()
}

internal class ProviderWatchlistStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("provider-watchlist", Context.MODE_PRIVATE)

    fun all(): List<ProviderContentRef> = runCatching {
        val items = JSONArray(prefs.getString(KEY_ITEMS, "[]"))
        (0 until items.length()).mapNotNull { index -> items.optJSONObject(index)?.toContentRef() }
    }.getOrDefault(emptyList())

    fun toggle(item: ProviderContentRef): List<ProviderContentRef> {
        val current = all().toMutableList()
        val index = current.indexOfFirst { it.provider.value == item.provider.value && it.link == item.link }
        if (index >= 0) current.removeAt(index) else current.add(item)
        val array = JSONArray()
        current.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
        return current
    }

    companion object {
        private const val KEY_ITEMS = "items"
    }
}

internal fun ProviderContentRef.toJson(): JSONObject = JSONObject()
    .put("provider", JSONObject()
        .put("value", provider.value)
        .put("displayName", provider.displayName)
        .put("author", provider.source.author)
        .put("sourceUrl", provider.source.url)
        .put("version", provider.version)
        .put("icon", provider.icon)
        .put("type", provider.type)
        .put("disabled", provider.disabled))
    .put("post", jsonObject(post))

internal fun JSONObject.toContentRef(): ProviderContentRef? = runCatching {
    val providerObject = getJSONObject("provider")
    val provider = ProviderExtension(
        value = providerObject.getString("value"),
        displayName = providerObject.getString("displayName"),
        source = ProviderSource(
            providerObject.getString("author"),
            providerObject.getString("sourceUrl"),
            providerObject.optBoolean("sourceIsDefault"),
        ),
        version = providerObject.optString("version"),
        icon = providerObject.optString("icon"),
        type = providerObject.optString("type", "global"),
        disabled = providerObject.optBoolean("disabled"),
        installedAt = providerObject.optLong("installedAt").takeIf { providerObject.has("installedAt") && !providerObject.isNull("installedAt") },
        lastUpdated = providerObject.optLong("lastUpdated").takeIf { providerObject.has("lastUpdated") && !providerObject.isNull("lastUpdated") },
    )
    ProviderContentRef(provider, getJSONObject("post").toMap())
}.getOrNull()

private fun JSONObject.toMap(): Map<String, Any?> = buildMap {
    val names = keys()
    while (names.hasNext()) {
        val name = names.next()
        put(name, valueAt(name))
    }
}

private fun JSONObject.valueAt(name: String): Any? = when (val value = opt(name)) {
    JSONObject.NULL -> null
    is JSONObject -> value.toMap()
    is JSONArray -> (0 until value.length()).map { index ->
        when (val child = value.opt(index)) {
            JSONObject.NULL -> null
            is JSONObject -> child.toMap()
            else -> child
        }
    }
    else -> value
}

private fun jsonObject(values: Map<String, Any?>): JSONObject = JSONObject().apply {
    values.forEach { (key, value) -> put(key, jsonValue(value)) }
}

private fun jsonValue(value: Any?): Any = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> jsonObject(value.entries.associate { it.key.toString() to it.value })
    is Iterable<*> -> JSONArray().apply { value.forEach { put(jsonValue(it)) } }
    else -> value
}
