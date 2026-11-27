package dev.airflix.nativeapp

internal data class Source(
    val label: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SourceSubtitle> = emptyList(),
    val type: String = "",
    val torrentHash: String? = null,
    val originalUrl: String = url,
    val resumeKey: String = url,
    val mediaTitle: String = label,
    val alternatives: List<Source> = emptyList(),
)

internal data class SourceSubtitle(
    val title: String,
    val language: String,
    val mimeType: String,
    val url: String,
)
