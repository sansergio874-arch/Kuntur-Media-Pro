package com.kuntur.mediapro.data

import java.io.BufferedReader
import java.io.Reader
import java.security.MessageDigest

/** Parser de listas IPTV M3U/M3U8 en streaming (apto para listas enormes). */
object M3uPlaylistParser {
    const val MAX_CHANNELS = 100_000
    private const val MAX_LINE_LENGTH = 65_536

    fun parse(content: String): List<MediaItem> = parse(content.reader())

    fun parse(reader: Reader): List<MediaItem> {
        val result = ArrayList<MediaItem>(1024)
        parseStreaming(reader) { item ->
            result.add(item)
            result.size < MAX_CHANNELS
        }
        return result
    }

    /**
     * Parsea línea a línea. [onItem] debe devolver false para detener.
     * No acumula la lista completa en memoria.
     */
    fun parseStreaming(reader: Reader, onItem: (MediaItem) -> Boolean) {
        val seenUrls = HashSet<String>(8192)
        val input = if (reader is BufferedReader) reader else reader.buffered(128 * 1024)
        var title: String? = null
        var logo: String? = null
        var group: String? = null
        val requestHeaders = LinkedHashMap<String, String>()
        var count = 0

        while (true) {
            val rawLine = input.readLine() ?: break
            if (rawLine.length > MAX_LINE_LENGTH) error("La lista contiene una línea demasiado larga.")
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    parseHeader(line.substringAfter(':'))?.let { (name, value) -> requestHeaders[name] = value }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val displayName = displayName(line)
                    title = displayName.ifBlank {
                        attribute(line, "tvg-name") ?: attribute(line, "name").orEmpty()
                    }
                    logo = attribute(line, "tvg-logo") ?: attribute(line, "logo")
                    group = attribute(line, "group-title") ?: attribute(line, "group")
                }
                line.isNotBlank() && !line.startsWith("#") && isStreamUrl(line) -> {
                    val normalizedUrl = line.substringBefore('|').trim()
                    val inlineHeaders = line.substringAfter('|', "").split('|')
                    inlineHeaders.forEach { token ->
                        parseHeader(token)?.let { (name, value) -> requestHeaders[name] = value }
                    }
                    if (normalizedUrl.isBlank() || !seenUrls.add(normalizedUrl)) {
                        title = null; logo = null; group = null; requestHeaders.clear()
                        continue
                    }
                    if (count >= MAX_CHANNELS) break
                    val streamTitle = title?.takeIf { it.isNotBlank() }
                        ?: group?.takeIf { it.isNotBlank() }
                        ?: normalizedUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Canal" }
                    val category = classify(streamTitle, group, normalizedUrl)
                    val logoOk = logo?.takeIf {
                        it.startsWith("https://", true) || it.startsWith("http://", true)
                    }
                    val item = MediaItem(
                        id = "iptv_${stableId(normalizedUrl)}",
                        title = streamTitle.take(120),
                        category = category,
                        streamUrl = normalizedUrl,
                        isPremium = false,
                        logoUrl = logoOk,
                        requestHeaders = requestHeaders.toMap()
                    )
                    count++
                    if (!onItem(item)) break
                    title = null
                    logo = null
                    group = null
                    requestHeaders.clear()
                }
            }
        }
    }

    private fun parseHeader(raw: String): Pair<String, String>? {
        val key = raw.substringBefore('=').trim().lowercase()
        val value = raw.substringAfter('=', "").trim().trim('"', '\'')
        if (value.isBlank()) return null
        val name = when (key) {
            "user-agent", "http-user-agent" -> "User-Agent"
            "referer", "http-referrer" -> "Referer"
            "origin" -> "Origin"
            "cookie" -> "Cookie"
            "authorization" -> "Authorization"
            else -> return null
        }
        return name to value.take(2048)
    }

    private fun isStreamUrl(line: String): Boolean {
        val l = line.lowercase()
        return l.startsWith("https://") || l.startsWith("http://") ||
            l.startsWith("rtmp://") || l.startsWith("rtsp://") ||
            l.startsWith("udp://") || l.startsWith("rtp://")
    }

    fun classify(title: String, groupTitle: String?, url: String): String {
        val g = (groupTitle ?: "").lowercase()
        val t = title.lowercase()
        val u = url.lowercase()

        val radioHints = listOf(
            "radio", "fm ", " am", "emisora", "music", "audio", "radio station",
            "radios", "rádio", "estacion", "estación"
        )
        val movieHints = listOf(
            "movie", "movies", "film", "films", "vod", "cinema", "película", "pelicula",
            "películas", "peliculas", "series", "serie", "on demand", "cine"
        )

        if (radioHints.any { g.contains(it) || t.contains(it) }) return "Radio"
        if (movieHints.any { g.contains(it) || t.contains(it) }) return "Película"

        if (u.contains(".mp3") || u.contains(".aac") || u.contains("/listen/") ||
            u.contains("radio") || u.contains("streamtheworld") || u.contains("zeno.fm") ||
            u.contains("icecast") || u.contains("shoutcast")
        ) return "Radio"

        if (u.endsWith(".mp4") || u.endsWith(".mkv") || u.endsWith(".avi") ||
            u.endsWith(".mov") || u.contains("/vod/") || u.contains("movie")
        ) return "Película"

        return "TV"
    }

    private fun stableId(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun displayName(line: String): String {
        var quote: Char? = null
        for (index in line.indices) {
            val char = line[index]
            if (quote == null && (char == '"' || char == '\'')) {
                quote = char
            } else if (quote == char) {
                quote = null
            } else if (char == ',' && quote == null) {
                return line.substring(index + 1).trim()
            }
        }
        return ""
    }

    private fun attribute(line: String, name: String): String? {
        val regex = Regex(Regex.escape(name) + "=(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
        val match = regex.find(line) ?: return null
        return (match.groupValues.getOrNull(1).orEmpty().ifBlank { match.groupValues.getOrNull(2).orEmpty() })
            .takeIf { it.isNotBlank() }
    }
}
