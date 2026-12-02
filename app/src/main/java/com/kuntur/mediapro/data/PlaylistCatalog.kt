package com.kuntur.mediapro.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Catálogo: base oficial + listas M3U importadas.
 * Las listas se guardan en disco y se cargan al abrir (sin re-descargar).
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

    @Volatile
    private var loadedFromDisk = false

    fun knownUrls(): HashSet<String> {
        val set = HashSet<String>()
        try {
            radios.forEach { set.add(it.streamUrl) }
            channels.forEach { set.add(it.streamUrl) }
            movies.forEach { set.add(it.streamUrl) }
        } catch (_: Throwable) {}
        return set
    }

    /** Carga todo lo guardado en disco una sola vez (rápido, sin red). */
    @Synchronized
    fun loadFromDisk(context: Context) {
        if (loadedFromDisk) return
        loadedFromDisk = true
        try {
            val cached = CatalogStore.loadAllItems(context)
            if (cached.isEmpty()) return
            importItems(cached)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun importItems(items: List<MediaItem>): Triple<Int, Int, Int> = Snapshot.withMutableSnapshot {
        val existing = knownUrls()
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

    /** Importa, guarda en disco de forma definitiva y actualiza el catálogo en memoria. */
    fun importAndPersist(context: Context, sourceUrl: String, items: List<MediaItem>): Triple<Int, Int, Int> {
        CatalogStore.writeItems(context, sourceUrl, items)
        return importItems(items)
    }

    fun saveSource(context: Context, url: String) {
        CatalogStore.saveSourceUrl(context, url)
    }

    fun removeSource(context: Context, url: String) {
        try {
            CatalogStore.removeSourceUrl(context, url)
            rebuildFromDisk(context)
        } catch (_: Throwable) {}
    }

    fun savedSources(context: Context): List<String> = CatalogStore.savedSources(context)

    fun clearImported(context: Context) {
        try {
            CatalogStore.clearAll(context)
            resetToBase()
            loadedFromDisk = true
        } catch (_: Throwable) {}
    }

    private fun rebuildFromDisk(context: Context) {
        resetToBase()
        loadedFromDisk = false
        loadFromDisk(context)
    }

    private fun resetToBase() {
        radios.clear()
        channels.clear()
        movies.clear()
        try { radios.addAll(MediaRepository.radios) } catch (_: Throwable) {}
        try { channels.addAll(MediaRepository.channels) } catch (_: Throwable) {}
        try { movies.addAll(MediaRepository.movies) } catch (_: Throwable) {}
    }
}
