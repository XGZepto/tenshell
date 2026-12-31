package dev.tenshell.hub

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/** The Hub's own database: conversations from notifications, drafts and priority contacts. */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "hub.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE talk(id TEXT PRIMARY KEY, app TEXT, name TEXT, many INT, mail INT, face BLOB, time INT, fresh INT, code TEXT)")
        db.execSQL("CREATE TABLE line(id INTEGER PRIMARY KEY, talk TEXT, mine INT, who TEXT, body TEXT, time INT, state INT, picture TEXT, UNIQUE(talk, time, body, mine))")
        db.execSQL("CREATE TABLE draft(talk TEXT PRIMARY KEY, body TEXT)")
        db.execSQL("CREATE TABLE dear(who TEXT PRIMARY KEY, yes INT)")
        onUpgrade(db, 1, 2)
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) { db.execSQL("CREATE TABLE face(talk TEXT, who TEXT, face BLOB, PRIMARY KEY(talk, who))") }

    class Kept(val id: String, val app: String, val name: String, val many: Boolean, val mail: Boolean, val face: Bitmap?, val time: Long, val fresh: Int, val code: String?, val last: String, val mine: Boolean, val picture: Boolean)

    fun talks(): List<Kept> = readableDatabase.rawQuery(
        "SELECT t.id, t.app, t.name, t.many, t.mail, t.face, t.time, t.fresh, t.code, l.body, l.mine, l.who, (SELECT COUNT(*) FROM line p WHERE p.talk = t.id AND p.picture IS NOT NULL) FROM talk t JOIN line l ON l.id = (SELECT id FROM line WHERE talk = t.id ORDER BY time DESC, id DESC LIMIT 1) ORDER BY t.time DESC LIMIT 300", null,
    ).use { c -> buildList { while (c.moveToNext()) {
        val many = c.getInt(3) == 1; val mine = c.getInt(10) == 1
        add(Kept(c.getString(0), c.getString(1), c.getString(2), many, c.getInt(4) == 1, picture(c.getBlob(5)), c.getLong(6), c.getInt(7), c.getString(8),
            (if (many && !mine && c.getString(11).isNotEmpty()) c.getString(11) + ": " else "") + c.getString(9), mine, c.getInt(12) > 0))
    } } }

    fun talk(id: String) = talks().firstOrNull { it.id == id }

    fun put(id: String, app: String, name: String, many: Boolean, mail: Boolean, face: Bitmap?, time: Long, code: String?) {
        val v = ContentValues().apply {
            put("app", app); put("name", name); put("many", if (many) 1 else 0); put("mail", if (mail) 1 else 0); put("time", time); put("code", code)
            if (face != null) put("face", bytes(face))
        }
        if (writableDatabase.update("talk", v, "id=?", arrayOf(id)) == 0) { v.put("id", id); v.put("fresh", 0); writableDatabase.insert("talk", null, v) }
    }

    /** Returns false if the message was already saved. */
    fun add(talk: String, mine: Boolean, who: String, body: String, time: Long, state: State, picture: String?): Boolean =
        writableDatabase.insertWithOnConflict("line", null, ContentValues().apply {
            put("talk", talk); put("mine", if (mine) 1 else 0); put("who", who); put("body", body); put("time", time); put("state", state.ordinal); put("picture", picture)
        }, SQLiteDatabase.CONFLICT_IGNORE) > 0

    /** True if the message is our own reply, repeated in the app's notification with the app's timestamp. */
    fun echoed(talk: String, body: String, time: Long): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM line WHERE talk=? AND mine=1 AND body=? AND ABS(time-?)<600000", arrayOf(talk, body, "$time")).use { it.moveToFirst() }

    fun fresh(talk: String, by: Int) = writableDatabase.execSQL(if (by > 0) "UPDATE talk SET fresh=fresh+$by WHERE id=?" else "UPDATE talk SET fresh=0 WHERE id=?", arrayOf(talk))
    fun state(talk: String, time: Long, s: State) = writableDatabase.execSQL("UPDATE line SET state=${s.ordinal} WHERE talk=? AND time=? AND mine=1", arrayOf(talk, time))
    fun drop(talk: String) { writableDatabase.delete("line", "talk=?", arrayOf(talk)); writableDatabase.delete("talk", "id=?", arrayOf(talk)) }
    fun dropLine(id: Long) = writableDatabase.delete("line", "id=?", arrayOf("$id"))

    /** Saves the picture of a group member. */
    fun face(talk: String, who: String, b: Bitmap) { writableDatabase.replace("face", null, ContentValues().apply { put("talk", talk); put("who", who); put("face", bytes(b)) }) }
    private fun faces(talk: String): Map<String, Bitmap?> = readableDatabase.rawQuery("SELECT who, face FROM face WHERE talk=?", arrayOf(talk)).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), picture(c.getBlob(1))) } }

    fun lines(talk: String): List<Line> = readableDatabase.rawQuery("SELECT id, mine, who, body, time, state, picture FROM (SELECT * FROM line WHERE talk=? ORDER BY time DESC, id DESC LIMIT 400) ORDER BY time, id", arrayOf(talk)).use { c ->
        val f = faces(talk); buildList { while (c.moveToNext()) add(Line(c.getLong(0), c.getInt(1) == 1, c.getString(2), c.getString(3), c.getLong(4), State.entries[c.getInt(5)], c.getString(6)?.let { listOf(Bit(android.net.Uri.parse(it), "image/*", "Picture")) } ?: emptyList(), face = f[c.getString(2)])) }
    }

    fun draft(talk: String): Draft? = readableDatabase.rawQuery("SELECT body FROM draft WHERE talk=?", arrayOf(talk)).use { if (it.moveToFirst()) Draft.of(it.getString(0)) else null }
    fun draft(talk: String, d: Draft?) {
        if (d == null || d.none) writableDatabase.delete("draft", "talk=?", arrayOf(talk))
        else writableDatabase.replace("draft", null, ContentValues().apply { put("talk", talk); put("body", d.kept()) })
    }
    fun drafts(): Map<String, Draft> = readableDatabase.rawQuery("SELECT talk, body FROM draft", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), Draft.of(c.getString(1))) } }

    fun dear(): Map<String, Boolean> = readableDatabase.rawQuery("SELECT who, yes FROM dear", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1) == 1) } }
    fun dear(who: String, yes: Boolean) { writableDatabase.replace("dear", null, ContentValues().apply { put("who", who); put("yes", if (yes) 1 else 0) }) }

    companion object {
        @Volatile private var one: Store? = null
        fun of(context: Context): Store = one ?: synchronized(this) { one ?: Store(context.applicationContext).also { one = it } }
        fun bytes(b: Bitmap): ByteArray = ByteArrayOutputStream().also { o ->
            val s = minOf(1f, 144f / maxOf(b.width, b.height)); val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
            Bitmap.createScaledBitmap(soft, maxOf(1, (b.width * s).toInt()), maxOf(1, (b.height * s).toInt()), true).compress(Bitmap.CompressFormat.PNG, 100, o)
        }.toByteArray()
        fun picture(b: ByteArray?): Bitmap? = b?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }
}
