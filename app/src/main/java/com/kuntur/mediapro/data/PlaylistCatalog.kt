package com.kuntur.mediapro.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.io.Reader

/**
 * Catálogo: base oficial en memoria + listas grandes en SQLite.
 */
object PlaylistCatalog {

    val radios: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.radios) } catch (_: Throwable) {}
    }
    val channels: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.channels) } catch (_: Throwable) {}
    }
    val movies: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.movies) } catch (_: Throwable) {}
    }

    val dbRadioCount = mutableStateOf(0)
    val dbChannelCount = mutableStateOf(0)
    val dbMovieCount = mutableStateOf(0)
    val dbTotalCount = mutableStateOf(0)

    @Volatile private var loaded = false

    fun refreshCounts(context: Context) {
        try {
            val db = ChannelDatabase.get(context)
            dbRadioCount.value = db.countByCategory("Radio")
            dbChannelCount.value = db.countByCategory("TV")
            dbMovieCount.value = db.countByCategory("Película")
            dbTotalCount.value = db.totalCount()
        } catch (_: Throwable) {}
    }

    fun radioTotal(context: Context): Int = try {
        MediaRepository.radios.size + ChannelDatabase.get(context).countByCategory("Radio")
    } catch (_: Throwable) { radios.size }

    fun channelTotal(context: Context): Int = try {
        MediaRepository.channels.size + ChannelDatabase.get(context).countByCategory("TV")
    } catch (_: Throwable) { channels.size }

    fun movieTotal(context: Context): Int = try {
        MediaRepository.movies.size + ChannelDatabase.get(context).countByCategory("Película")
    } catch (_: Throwable) { movies.size }

    @Synchronized
    fun loadFromDisk(context: Context) {
        if (loaded) {
            refreshCounts(context)
            return
        }
        loaded = true
        try {
            val legacy = CatalogStore.loadAllItems(context)
            if (legacy.isNotEmpty() && ChannelDatabase.get(context).totalCount() == 0) {
                ChannelDatabase.get(context).insertBatch(legacy, "legacy")
            }
        } catch (_: Throwable) {}
        refreshCounts(context)
    }

    /**
     * Importa desde un Reader en streaming → SQLite (sin lista completa en RAM).
     */
    fun importStreaming(context: Context, sourceUrl: String, reader: Reader): Triple<Int, Int, Int> {
        val key = CatalogStore.sourceKey(sourceUrl)
        val db = ChannelDatabase.get(context)
        // Quitar importación previa de la misma fuente
        try { db.removeSource(sourceUrl) } catch (_: Throwable) {}

        var r = 0
        var c = 0
        var m = 0
        val batch = ArrayList<MediaItem>(500)

        fun flush() {
            if (batch.isEmpty()) return
            db.insertBatch(ArrayList(batch), key)
            batch.clear()
        }

        M3uPlaylistParser.parseStreaming(reader) { item ->
            when (item.category.lowercase()) {
                "radio" -> r++
                "película", "pelicula" -> m++
                else -> c++
            }
            batch.add(item)
            if (batch.size >= 500) flush()
            true
        }
        flush()

        val total = r + c + m
        db.upsertSource(sourceUrl, key, total)
        CatalogStore.saveSourceUrl(context, sourceUrl)
        refreshCounts(context)
        return Triple(r, c, m)
    }

    fun importAndPersist(context: Context, sourceUrl: String, items: List<MediaItem>): Triple<Int, Int, Int> {
        val key = CatalogStore.sourceKey(sourceUrl)
        val db = ChannelDatabase.get(context)
        var r = 0
        var c = 0
        var m = 0
        val batch = ArrayList<MediaItem>(500)
        fun flush() {
            if (batch.isEmpty()) return
            db.insertBatch(batch, key)
            batch.clear()
        }
        for (item in items) {
            if (item.streamUrl.isBlank()) continue
            when (item.category.lowercase()) {
                "radio" -> r++
                "película", "pelicula" -> m++
                else -> c++
            }
            batch.add(item)
            if (batch.size >= 500) flush()
        }
        flush()
        db.upsertSource(sourceUrl, key, r + c + m)
        CatalogStore.saveSourceUrl(context, sourceUrl)
        refreshCounts(context)
        return Triple(r, c, m)
    }

    fun queryPage(context: Context, category: String, offset: Int, limit: Int, search: String = ""): List<MediaItem> {
        val page = try {
            ChannelDatabase.get(context).queryPage(category, offset, limit, search)
        } catch (_: Throwable) {
            emptyList()
        }
        if (offset == 0 && search.isBlank()) {
            val base = when (category.lowercase()) {
                "radio" -> MediaRepository.radios
                "película", "pelicula" -> MediaRepository.movies
                else -> MediaRepository.channels
            }
            return base + page
        }
        return page
    }

    fun savedSources(context: Context): List<String> {
        return try {
            val fromDb = ChannelDatabase.get(context).listSources()
            if (fromDb.isNotEmpty()) fromDb else CatalogStore.savedSources(context)
        } catch (_: Throwable) {
            CatalogStore.savedSources(context)
        }
    }

    fun removeSource(context: Context, url: String) {
        try {
            ChannelDatabase.get(context).removeSource(url)
            CatalogStore.removeSourceUrl(context, url)
            refreshCounts(context)
        } catch (_: Throwable) {}
    }

    fun clearImported(context: Context) {
        try {
            ChannelDatabase.get(context).clearAll()
            CatalogStore.clearAll(context)
            refreshCounts(context)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun importItems(items: List<MediaItem>): Triple<Int, Int, Int> = Snapshot.withMutableSnapshot {
        val existing = HashSet<String>().apply {
            radios.forEach { add(it.streamUrl) }
            channels.forEach { add(it.streamUrl) }
            movies.forEach { add(it.streamUrl) }
        }
        val newRadios = ArrayList<MediaItem>()
        val newChannels = ArrayList<MediaItem>()
        val newMovies = ArrayList<MediaItem>()
        items.forEach { item ->
            if (item.streamUrl.isBlank() || !existing.add(item.streamUrl)) return@forEach
            when (item.category.lowercase()) {
                "radio" -> newRadios.add(item)
                "película", "pelicula" -> newMovies.add(item)
                else -> newChannels.add(item.copy(category = "TV"))
            }
        }
        if (newRadios.isNotEmpty()) radios.addAll(newRadios)
        if (newChannels.isNotEmpty()) channels.addAll(newChannels)
        if (newMovies.isNotEmpty()) movies.addAll(newMovies)
        Triple(newRadios.size, newChannels.size, newMovies.size)
    }
}
