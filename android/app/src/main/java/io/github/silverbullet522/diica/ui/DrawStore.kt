package io.github.silverbullet522.diica.ui

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.contentValuesOf
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item

/** Application-private draw ledger. A batch, copy counts and offline catalogue commit together. */
internal class DrawStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "starlight.db", null, 1,
    { throw SQLiteDatabaseCorruptException("抽卡存档损坏，已保留原文件") },
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE packs (
            source TEXT NOT NULL, pack TEXT NOT NULL, summary TEXT NOT NULL, PRIMARY KEY(source, pack))""")
        db.execSQL("""CREATE TABLE catalog (
            source TEXT NOT NULL, pack TEXT NOT NULL, chunk INTEGER NOT NULL, cards TEXT NOT NULL,
            PRIMARY KEY(source, pack, chunk))""")
        db.execSQL("""CREATE TABLE history (
            id INTEGER PRIMARY KEY, source TEXT NOT NULL, pack TEXT NOT NULL, played INTEGER NOT NULL, cards TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX recent ON history(source, pack, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("不支持的抽卡存档版本")
    }

    fun summaries(): Map<DrawKey, SavedPack> = buildMap {
        readableDatabase.rawQuery("SELECT source, pack, summary FROM packs", null).use { cursor ->
            while (cursor.moveToNext()) {
                val key = DrawKey(cursor.getString(0), cursor.getString(1))
                put(key, DrawCodec.summary(key, cursor.getString(2)))
            }
        }
    }

    private val DrawKey.ids get() = arrayOf(source, packId)

    fun catalog(key: DrawKey): DrawPool? {
        val cards = mutableListOf<Item>()
        readableDatabase.rawQuery("SELECT cards FROM catalog WHERE source=? AND pack=? ORDER BY chunk", key.ids)
            .use { cursor ->
                while (cursor.moveToNext()) cards += DrawCodec.catalog(cursor.getString(0))
            }
        return cards.takeIf { it.isNotEmpty() }?.let(::DrawPool)
    }

    fun history(key: DrawKey, before: Long): List<DrawBatch> = buildList {
        readableDatabase.rawQuery("""SELECT id, played, cards FROM history
            WHERE source=? AND pack=? AND id < ? ORDER BY id DESC LIMIT $PAGE_SIZE""", key.ids + before.toString())
            .use { cursor ->
                while (cursor.moveToNext()) add(DrawBatch(cursor.getLong(0), cursor.getLong(1),
                    DrawCodec.batch(cursor.getString(2))))
            }
    }

    /** Read the committed counts inside the transaction. Only publish results after endTransaction succeeds. */
    fun save(artist: ArtistRecord, pack: Collection, pool: DrawPool, cards: List<Item>, time: Long,
             cacheCatalog: Boolean): DrawUpdate {
        val key = DrawKey(pack)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val saved = db.rawQuery("SELECT summary FROM packs WHERE source=? AND pack=?", key.ids).use {
                if (it.moveToFirst()) DrawCodec.summary(key, it.getString(0)) else null
            }
            val update = recordDraw(artist, pack.copy(itemCount = pool.size), saved?.counts.orEmpty(), cards, pool.cards)
            db.insertOrThrow("history", null, contentValuesOf("source" to key.source, "pack" to key.packId,
                "played" to time, "cards" to DrawCodec.batch(update.cards)))
            db.execSQL("INSERT OR REPLACE INTO packs(source, pack, summary) VALUES (?,?,?)",
                arrayOf(key.source, key.packId, DrawCodec.summary(update.summary)))
            if (cacheCatalog || saved == null) {
                db.delete("catalog", "source=? AND pack=?", key.ids)
                // Bounded rows work on older Android CursorWindow sizes even for large packs.
                pool.cards.chunked(64).forEachIndexed { chunk, part ->
                    db.insertOrThrow("catalog", null, contentValuesOf("source" to key.source, "pack" to key.packId,
                        "chunk" to chunk, "cards" to DrawCodec.catalog(part)))
                }
            }
            db.setTransactionSuccessful()
            return update
        } finally {
            db.endTransaction()
        }
    }

    companion object { const val PAGE_SIZE = 24 }
}
