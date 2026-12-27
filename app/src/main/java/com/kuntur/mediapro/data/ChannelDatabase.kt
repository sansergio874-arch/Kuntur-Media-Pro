package com.kuntur.mediapro.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** SQLite indexado para listas IPTV grandes, con varias fuentes por URL. */
class ChannelDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        createChannelsTable(db, "channels")
        createIndexes(db)
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS sources (
                url TEXT PRIMARY KEY NOT NULL,
                source_key TEXT NOT NULL,
                count INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP INDEX IF EXISTS idx_cat")
            db.execSQL("DROP INDEX IF EXISTS idx_title")
            db.execSQL("DROP INDEX IF EXISTS idx_source")
            db.execSQL("DROP INDEX IF EXISTS idx_stream")
            createChannelsTable(db, "channels_v2")
            db.execSQL("""
                INSERT OR IGNORE INTO channels_v2(id,title,category,stream_url,logo_url,request_headers,source_key)
                SELECT id,title,category,stream_url,logo_url,'',source_key FROM channels
            """.trimIndent())
            db.execSQL("DROP TABLE channels")
            db.execSQL("ALTER TABLE channels_v2 RENAME TO channels")
            createIndexes(db)
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS sources (
                    url TEXT PRIMARY KEY NOT NULL,
                    source_key TEXT NOT NULL,
                    count INTEGER NOT NULL DEFAULT 0
                )
            """.trimIndent())
        }
    }

    private fun createChannelsTable(db: SQLiteDatabase, table: String) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $table (
                id TEXT NOT NULL,
                title TEXT NOT NULL,
                category TEXT NOT NULL,
                stream_url TEXT NOT NULL,
                logo_url TEXT,
                request_headers TEXT NOT NULL DEFAULT '',
                source_key TEXT NOT NULL,
                PRIMARY KEY(id, source_key)
            )
        """.trimIndent())
    }

    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cat ON channels(category)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_title ON channels(title)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_source ON channels(source_key)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_stream ON channels(stream_url)")
    }

    /** Registra o actualiza los metadatos de una lista ya importada. */
    fun upsertSource(url: String, sourceKey: String, count: Int) {
        writableDatabase.replace("sources", null, ContentValues().apply {
            put("url", url.trim())
            put("source_key", sourceKey)
            put("count", count)
        })
    }

    /** Cambia la versión activa solo después de completar la descarga y el parseo. */
    fun commitStagedSource(url: String, sourceKey: String, stagingKey: String, count: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("channels", "source_key=?", arrayOf(sourceKey))
            db.execSQL("UPDATE channels SET source_key=? WHERE source_key=?", arrayOf(sourceKey, stagingKey))
            db.replace("sources", null, ContentValues().apply {
                put("url", url.trim())
                put("source_key", sourceKey)
                put("count", count)
            })
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun removeStagedSource(stagingKey: String) {
        writableDatabase.delete("channels", "source_key=?", arrayOf(stagingKey))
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
                stmt.bindString(6, JSONObject(item.requestHeaders).toString())
                stmt.bindString(7, sourceKey)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun queryByIds(ids: Set<String>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        val out = ArrayList<MediaItem>()
        ids.toList().chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val sql = "SELECT id,title,category,stream_url,logo_url,request_headers FROM channels WHERE id IN ($placeholders) AND rowid IN (SELECT MIN(rowid) FROM channels GROUP BY stream_url)"
            readableDatabase.rawQuery(sql, chunk.toTypedArray()).use { c ->
                while (c.moveToNext()) {
                    val headers = try {
                        val json = JSONObject(c.getString(5))
                        json.keys().asSequence().associateWith { json.optString(it) }
                    } catch (_: Throwable) { emptyMap() }
                    out.add(MediaItem(
                        id = c.getString(0),
                        title = c.getString(1),
                        category = c.getString(2),
                        streamUrl = c.getString(3),
                        logoUrl = c.getString(4),
                        requestHeaders = headers
                    ))
                }
            }
        }
        return out
    }

    fun countByCategory(category: String): Int {
        val where = when (category.lowercase()) {
            "radio" -> "lower(category)='radio'"
            "película", "pelicula" -> "lower(category) IN ('película','pelicula')"
            else -> "lower(category) NOT IN ('radio','película','pelicula')"
        }
        readableDatabase.rawQuery("SELECT COUNT(DISTINCT stream_url) FROM channels WHERE $where", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun totalCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(DISTINCT stream_url) FROM channels", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun queryPage(
        category: String,
        offset: Int,
        limit: Int,
        search: String = "",
        excludedUrls: Set<String> = emptySet()
    ): List<MediaItem> {
        if (limit <= 0 || offset < 0) return emptyList()
        val out = ArrayList<MediaItem>(limit)
        val args = ArrayList<String>()
        val where = StringBuilder()
        when (category.lowercase()) {
            "radio" -> where.append("lower(category)='radio'")
            "película", "pelicula" -> where.append("lower(category) IN ('película','pelicula')")
            else -> where.append("lower(category) NOT IN ('radio','película','pelicula')")
        }
        where.append(" AND rowid IN (SELECT MIN(rowid) FROM channels GROUP BY stream_url)")
        if (search.isNotBlank()) {
            where.append(" AND title LIKE ?")
            args.add("%${search.trim()}%")
        }
        if (excludedUrls.isNotEmpty()) {
            where.append(" AND stream_url NOT IN (${excludedUrls.joinToString(",") { "?" }})")
            args.addAll(excludedUrls)
        }
        val sql = "SELECT id,title,category,stream_url,logo_url,request_headers FROM channels WHERE $where ORDER BY title COLLATE NOCASE LIMIT ? OFFSET ?"
        args.add(limit.toString())
        args.add(offset.toString())
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val headers = try {
                    val json = JSONObject(c.getString(5))
                    json.keys().asSequence().associateWith { json.optString(it) }
                } catch (_: Throwable) { emptyMap() }
                out.add(
                    MediaItem(
                        id = c.getString(0),
                        title = c.getString(1),
                        category = c.getString(2),
                        streamUrl = c.getString(3),
                        logoUrl = c.getString(4),
                        requestHeaders = headers
                    )
                )
            }
        }
        return out
    }

    companion object {
        private const val DB_NAME = "kuntur_channels.db"
        private const val DB_VERSION = 2

        @Volatile private var instance: ChannelDatabase? = null

        fun get(context: Context): ChannelDatabase =
            instance ?: synchronized(this) {
                instance ?: ChannelDatabase(context.applicationContext).also { instance = it }
            }
    }
}
