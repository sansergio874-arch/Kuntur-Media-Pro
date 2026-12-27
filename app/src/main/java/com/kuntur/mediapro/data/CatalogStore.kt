package com.kuntur.mediapro.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Guarda las listas importadas en archivos locales.
 * Al abrir la app se leen del disco (rápido), sin volver a descargar.
 */
object CatalogStore {

    private const val DIR = "iptv_cache"
    private const val PREFS = "kuntur_iptv_sources"
    private const val KEY_SOURCES = "sources"

    private fun dir(context: Context): File =
        File(context.filesDir, DIR).also { if (!it.exists()) it.mkdirs() }

    fun sourceKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun saveSourceUrl(context: Context, url: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val set = HashSet(prefs.getStringSet(KEY_SOURCES, emptySet()).orEmpty())
            set.add(url.trim())
            prefs.edit().putStringSet(KEY_SOURCES, set).commit()
        } catch (_: Throwable) {}
    }

    fun removeSourceUrl(context: Context, url: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val set = HashSet(prefs.getStringSet(KEY_SOURCES, emptySet()).orEmpty())
            val target = url.trim()
            set.removeAll { it.trim() == target }
            prefs.edit().putStringSet(KEY_SOURCES, set).commit()
            val f = File(dir(context), sourceKey(target) + ".json")
            if (f.exists()) f.delete()
        } catch (_: Throwable) {}
    }

    fun clearAll(context: Context) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
            dir(context).listFiles()?.forEach { it.delete() }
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

    fun writeItems(context: Context, sourceUrl: String, items: List<MediaItem>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("title", item.title)
                        .put("category", item.category)
                        .put("streamUrl", item.streamUrl)
                        .put("logoUrl", item.logoUrl ?: JSONObject.NULL)
                        .put("isPremium", item.isPremium)
                )
            }
            val root = JSONObject()
                .put("source", sourceUrl.trim())
                .put("count", items.size)
                .put("items", arr)
            val file = File(dir(context), sourceKey(sourceUrl) + ".json")
            file.writeText(root.toString(), Charsets.UTF_8)
            saveSourceUrl(context, sourceUrl)
        } catch (_: Throwable) {}
    }

    fun loadAllItems(context: Context): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        try {
            val files = dir(context).listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
            for (file in files) {
                try {
                    val root = JSONObject(file.readText(Charsets.UTF_8))
                    val arr = root.optJSONArray("items") ?: continue
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val stream = o.optString("streamUrl", "")
                        if (stream.isBlank()) continue
                        out.add(
                            MediaItem(
                                id = o.optString("id", "iptv_$i"),
                                title = o.optString("title", stream).ifBlank { stream },
                                category = o.optString("category", "TV"),
                                streamUrl = stream,
                                isPremium = o.optBoolean("isPremium", false),
                                logoUrl = o.optString("logoUrl", null).takeIf { !it.isNullOrBlank() && it != "null" }
                            )
                        )
                    }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        return out
    }

    fun hasCache(context: Context): Boolean {
        return try {
            dir(context).listFiles()?.any { it.name.endsWith(".json") } == true
        } catch (_: Throwable) {
            false
        }
    }
}
