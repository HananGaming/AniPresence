package com.anipresence.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class MappingRecord(
    val packageName: String,
    val seriesNorm: String,
    val seriesTitle: String,
    val anilistId: Long = 0,
    val malId: Long = 0,
    val coverUrl: String = "",
    val anilistUrl: String = "",
    val malUrl: String = "",
    val anilistProgress: Int = 0,
    val malProgress: Int = 0,
)

data class SyncJob(
    val id: Long,
    val provider: String, // "anilist" | "mal"
    val mediaId: Long,
    val progress: Int,
    val attempts: Int,
)

/**
 * Local store: confirmed/auto-confirmed title mappings and the coalesced
 * sync queue. Framework SQLite (no Room/KSP dependency in this build).
 * All methods are synchronized; the helper is used from background threads.
 */
class MediaDbHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "anipresence.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE mappings(
                package_name TEXT NOT NULL,
                series_norm TEXT NOT NULL,
                series_title TEXT NOT NULL,
                anilist_id INTEGER NOT NULL DEFAULT 0,
                mal_id INTEGER NOT NULL DEFAULT 0,
                cover_url TEXT NOT NULL DEFAULT '',
                anilist_url TEXT NOT NULL DEFAULT '',
                mal_url TEXT NOT NULL DEFAULT '',
                anilist_progress INTEGER NOT NULL DEFAULT 0,
                mal_progress INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(package_name, series_norm)
            )"""
        )
        db.execSQL(
            """CREATE TABLE sync_queue(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                provider TEXT NOT NULL,
                media_id INTEGER NOT NULL,
                progress INTEGER NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                UNIQUE(provider, media_id)
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS mappings")
        db.execSQL("DROP TABLE IF EXISTS sync_queue")
        onCreate(db)
    }

    @Synchronized
    fun findMapping(packageName: String, seriesNorm: String): MappingRecord? {
        val db = readableDatabase
        db.query(
            "mappings",
            null,
            "package_name=? AND series_norm=?",
            arrayOf(packageName, seriesNorm),
            null, null, null
        ).use { c ->
            if (!c.moveToFirst()) return null
            return MappingRecord(
                packageName = c.getString(0),
                seriesNorm = c.getString(1),
                seriesTitle = c.getString(2),
                anilistId = c.getLong(3),
                malId = c.getLong(4),
                coverUrl = c.getString(5),
                anilistUrl = c.getString(6),
                malUrl = c.getString(7),
                anilistProgress = c.getInt(8),
                malProgress = c.getInt(9),
            )
        }
    }

    /** Insert or merge a mapping (non-zero/empty fields win). */
    @Synchronized
    fun upsertMapping(rec: MappingRecord) {
        val existing = findMapping(rec.packageName, rec.seriesNorm)
        val merged = if (existing == null) rec else rec.copy(
            anilistId = rec.anilistId.takeIf { it != 0L } ?: existing.anilistId,
            malId = rec.malId.takeIf { it != 0L } ?: existing.malId,
            coverUrl = rec.coverUrl.ifBlank { existing.coverUrl },
            anilistUrl = rec.anilistUrl.ifBlank { existing.anilistUrl },
            malUrl = rec.malUrl.ifBlank { existing.malUrl },
            anilistProgress = maxOf(rec.anilistProgress, existing.anilistProgress),
            malProgress = maxOf(rec.malProgress, existing.malProgress),
        )
        val v = ContentValues().apply {
            put("package_name", merged.packageName)
            put("series_norm", merged.seriesNorm)
            put("series_title", merged.seriesTitle)
            put("anilist_id", merged.anilistId)
            put("mal_id", merged.malId)
            put("cover_url", merged.coverUrl)
            put("anilist_url", merged.anilistUrl)
            put("mal_url", merged.malUrl)
            put("anilist_progress", merged.anilistProgress)
            put("mal_progress", merged.malProgress)
        }
        writableDatabase.insertWithOnConflict(
            "mappings", null, v, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun updateProgressById(provider: String, mediaId: Long, progress: Int) {
        val col = if (provider == "anilist") "anilist_id" else "mal_id"
        val pcol = if (provider == "anilist") "anilist_progress" else "mal_progress"
        val v = ContentValues().apply { put(pcol, progress) }
        writableDatabase.update("mappings", v, "$col=$mediaId", null)
    }

    /** Coalesced queue insert: one pending job per provider+media. */
    @Synchronized
    fun enqueueSync(provider: String, mediaId: Long, progress: Int) {
        if (mediaId <= 0 || progress <= 0) return
        val v = ContentValues().apply {
            put("provider", provider)
            put("media_id", mediaId)
            put("progress", progress)
            put("attempts", 0)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "sync_queue", null, v, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun pendingJobs(): List<SyncJob> {
        val out = mutableListOf<SyncJob>()
        readableDatabase.query(
            "sync_queue", null, null, null, null, null, "created_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                out += SyncJob(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3), c.getInt(4))
            }
        }
        return out
    }

    @Synchronized
    fun deleteJob(id: Long) {
        writableDatabase.delete("sync_queue", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun bumpAttempts(id: Long) {
        writableDatabase.execSQL(
            "UPDATE sync_queue SET attempts = attempts + 1 WHERE id=?",
            arrayOf(id.toString())
        )
    }
}
