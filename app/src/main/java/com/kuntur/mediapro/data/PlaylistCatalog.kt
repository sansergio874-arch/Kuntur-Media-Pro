package com.kuntur.mediapro.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Catálogo dinámico: bases oficiales + listas M3U importadas,
 * separadas en radios, canales y películas.
 * Las listas se guardan de forma permanente en SharedPreferences.
 */
object PlaylistCatalog {

    private const val PREFS = "kuntur_iptv_sources"
    private const val KEY_SOURCES = "sources"

    val radios: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.radios) } catch (_: Throwable) {}
    }
    val channels: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.channels) } catch (_: Throwable) {}
    }
    val movies: SnapshotStateList<MediaItem> = mutableStateListOf<MediaItem>().apply {
        try { addAll(MediaRepository.movies) } catch (_: Throwable) {}
    }

    fun knownUrls(): HashSet<String> {
        val set = HashSet<String>()
        try {
            radios.forEach { set.add(it.streamUrl) }
            channels.forEach { set.add(it.streamUrl) }
            movies.forEach { set.add(it.streamUrl) }
        } catch (_: Throwable) {}
        return set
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

    /** Guarda la URL de forma permanente. */
    fun saveSource(context: Context, url: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val set = HashSet(prefs.getStringSet(KEY_SOURCES, emptySet()).orEmpty())
            set.add(url.trim())
            prefs.edit().putStringSet(KEY_SOURCES, set).commit()
        } catch (_: Throwable) {}
    }

    /**
     * Elimina una URL específica, limpia el catálogo y deja solo la base.
     * Las demás listas se recargan al reiniciar la app (LaunchedEffect).
     */
    fun removeSource(context: Context, url: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // Copia nueva del set (evita el bug de SharedPreferences con el mismo Set)
            val set = HashSet(prefs.getStringSet(KEY_SOURCES, emptySet()).orEmpty())
            val target = url.trim()
            set.remove(target)
            // También intentar sin espacios / con variaciones
            set.removeAll { it.trim() == target }
            prefs.edit().putStringSet(KEY_SOURCES, set).commit()
            resetToBase()
        } catch (_: Throwable) {}
    }

    fun savedSources(context: Context): List<String> {
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            HashSet(prefs.getStringSet(KEY_SOURCES, emptySet()).orEmpty()).toList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Elimina todas las listas importadas y restaura el catálogo base. */
    fun clearImported(context: Context) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
            resetToBase()
        } catch (_: Throwable) {}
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
