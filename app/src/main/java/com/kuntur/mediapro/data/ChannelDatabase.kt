package com.kuntur.mediapro.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Almacenamiento en SQLite para listas IPTV grandes.
 * Evita OutOfMemory al no cargar 100k+ ítems en memoria Compose.
 */
class ChannelDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS channels (
                id TEXT NOT NULL,
                title TEXT NOT NULL,
                category TEXT NOT NULL,
                stream_url TEXT NOT NULL,
                logo_url TEXT,
                request_headers TEXT NOT NULL DEFAULT '',
                source_key TEXT NOT NULL,
                PRIMARY KEY(id, source_key)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cat ON channels(category)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_title ON channels(title)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_source ON channels(source_key)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_stream ON channels(stream_url)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sources (
                url TEXT PRIMARY KEY NOT NULL,
                source_key TEXT NOT NULL,
                count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS channels")
        db.execSQL("DROP TABLE IF EXISTS sources")
        onCreate(db)
    }

    fun upsertSource(url: String, sourceKey: String, count: Int) {
        writableDatabase.replace(
            "sources",
            null,
            ContentValues().apply {
                put("url", url.trim())
                put("source_key", sourceKey)
                put("count", count)
            }
        )
    }

    fun removeSource(url: String) {
        val key = CatalogStore.sourceKey(url)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("channels", "source_key=?", arrayOf(key))
            db.delete("sources", "url=?", arrayOf(url.trim()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("channels", null, null)
            db.delete("sources", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listSources(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT url FROM sources ORDER BY url", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun insertBatch(items: List<MediaItem>, sourceKey: String) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                "INSERT OR REPLACE INTO channels(id,title,category,stream_url,logo_url,request_headers,source_key) VALUES(?,?,?,?,?,?,?)"
            )
            for (item in items) {
                stmt.clearBindings()
                stmt.bindString(1, item.id)
                stmt.bindString(2, item.title)
                stmt.bindString(3, item.category)
                stmt.bindString(4, item.streamUrl)
                if (item.logoUrl.isNullOrBlank()) stmt.bindNull(5) else stmt.bindString(5, item.logoUrl)
                stmt.bindString(6, headersToJson(item.requestHeaders))
                stmt.bindString(7, sourceKey)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun countByCategory(category: String): Int {
        val sql = when (category.lowercase()) {
            "radio" -> "SELECT COUNT(DISTINCT stream_url) FROM channels WHERE lower(category)='radio'"
            "película", "pelicula" -> "SELECT COUNT(DISTINCT stream_url) FROM channels WHERE lower(category) IN ('película','pelicula')"
            else -> "SELECT COUNT(DISTINCT stream_url) FROM channels WHERE lower(category) NOT IN ('radio','película','pelicula')"
        }
        readableDatabase.rawQuery(sql, null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun totalCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(DISTINCT stream_url) FROM channels", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun queryPage(category: String, offset: Int, limit: Int, search: String = ""): List<MediaItem> {
        val out = ArrayList<MediaItem>(limit)
        val args = ArrayList<String>()
        val where = StringBuilder()
        when (category.lowercase()) {
            "radio" -> where.append("lower(category)='radio'")
            "película", "pelicula" -> where.append("lower(category) IN ('película','pelicula')")
            else -> where.append("lower(category) NOT IN ('radio','película','pelicula')")
        }
        if (search.isNotBlank()) {
            where.append(" AND title LIKE ?")
            args.add("%${search.trim()}%")
        }
        val sql = "SELECT id,title,category,stream_url,logo_url,request_headers FROM channels WHERE $where ORDER BY title COLLATE NOCASE LIMIT ? OFFSET ?"
        args.add(limit.toString())
        args.add(offset.toString())
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            val iId = c.getColumnIndex("id")
            val iTitle = c.getColumnIndex("title")
            val iCat = c.getColumnIndex("category")
            val iUrl = c.getColumnIndex("stream_url")
            val iLogo = c.getColumnIndex("logo_url")
            val iHeaders = c.getColumnIndex("request_headers")
            while (c.moveToNext()) {
                out.add(
                    MediaItem(
                        id = c.getString(iId),
                        title = c.getString(iTitle),
                        category = c.getString(iCat),
                        streamUrl = c.getString(iUrl),
                        logoUrl = c.getString(iLogo),
                        requestHeaders = headersFromJson(c.getString(iHeaders))
                    )
                )
            }
        }
        return out
    }

    private fun headersToJson(headers: Map<String, String>): String =
        org.json.JSONObject(headers).toString()

    private fun headersFromJson(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val json = org.json.JSONObject(raw)
            json.keys().asSequence().associateWith { json.optString(it) }
        } catch (_: Throwable) { emptyMap() }
    }

    companion object {
        private const val DB_NAME = "kuntur_channels.db"
        private const val DB_VERSION = 1

        @Volatile private var instance: ChannelDatabase? = null

        fun get(context: Context): ChannelDatabase {
            return instance ?: synchronized(this) {
                instance ?: ChannelDatabase(context.applicationContext).also { instance = it }
            }
        }
    }
}
