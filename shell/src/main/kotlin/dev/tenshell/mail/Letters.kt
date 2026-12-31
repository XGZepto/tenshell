package dev.tenshell.mail

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One mailbox. [days] is how much mail is kept on the phone, 0 for all. [trouble] says why it can't be
 * reached.
 */
class Box(val id: Long, val address: String, val name: String, val label: String, val user: String, val incoming: Place, val outgoing: Place, val sign: String, val push: Boolean, val days: Int, val trouble: String, val told: Long)
class Shelved(val id: Long, val box: Long, val path: String, val name: String, val role: Role, val opens: Boolean, val valid: Long, val fresh: Int, val mark: Char)

/** A message in a list. [folder] and [role] say where it is. A [uid] below 0 means it is not on the server. */
class Letter(
    val id: Long, val box: Long, val folder: Long, val role: Role, val uid: Long, val mid: String, val refs: List<String>, val thread: String, val who: Whose, val to: List<Whose>, val cc: List<Whose>, val bcc: List<Whose>, val reply: List<Whose>,
    val subject: String, val brief: String, val time: Long, val seen: Boolean, val flag: Boolean, val answered: Long, val forwarded: Long, val rank: Int, val files: Int, val here: Boolean, val trouble: String,
) {
    val titled get() = subject.ifEmpty { "No Subject" }
    val out get() = role == Role.OUT
}
/** A message's content. A piece's [file] is null until it is downloaded. */
class Body(val text: String, val html: String?, val pieces: List<Kept>)
class Kept(val id: Long, val piece: Piece, val file: File?)

/** The messages stored on the phone. */
class Letters private constructor(private val context: Context) : SQLiteOpenHelper(context, "mail.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true); db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE box(id INTEGER PRIMARY KEY, address TEXT, name TEXT, label TEXT, user TEXT, secret BLOB, incoming TEXT, outgoing TEXT, sign TEXT, push INT, days INT, trouble TEXT DEFAULT '', told INT)")
        db.execSQL("CREATE TABLE folder(id INTEGER PRIMARY KEY, box INT REFERENCES box(id) ON DELETE CASCADE, path TEXT, name TEXT, role INT, opens INT, valid INT DEFAULT 0, mark TEXT, UNIQUE(box, path))")
        db.execSQL("CREATE TABLE letter(id INTEGER PRIMARY KEY, box INT REFERENCES box(id) ON DELETE CASCADE, folder INT REFERENCES folder(id) ON DELETE CASCADE, uid INT, mid TEXT, refs TEXT, thread TEXT, who TEXT, whom TEXT, cc TEXT, bcc TEXT, reply TEXT, " +
            "subject TEXT, brief TEXT DEFAULT '', time INT, seen INT, flag INT, answered INT DEFAULT 0, forwarded INT DEFAULT 0, rank INT, files INT, here INT DEFAULT 0, trouble TEXT DEFAULT '', body TEXT, html TEXT, UNIQUE(folder, uid))")
        db.execSQL("CREATE INDEX letters ON letter(folder, time)"); db.execSQL("CREATE INDEX threads ON letter(box, thread)")
        db.execSQL("CREATE TABLE piece(id INTEGER PRIMARY KEY, letter INT REFERENCES letter(id) ON DELETE CASCADE, path TEXT, name TEXT, type TEXT, size INT, cid TEXT, file TEXT, words INT)")
        db.execSQL("CREATE INDEX pieces ON piece(letter)")
        db.execSQL("CREATE TABLE job(id INTEGER PRIMARY KEY, box INT REFERENCES box(id) ON DELETE CASCADE, what TEXT, data TEXT)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {}

    private fun <T> ask(sql: String, vararg a: Any, row: (Cursor) -> T): List<T> = readableDatabase.rawQuery(sql, a.map { "$it" }.toTypedArray()).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }
    private fun run(sql: String, vararg a: Any?) = writableDatabase.execSQL(sql, a)

    // ---- Mailboxes

    fun boxes(): List<Box> = ask("SELECT id, address, name, label, user, incoming, outgoing, sign, push, days, trouble, told FROM box ORDER BY id") {
        Box(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), Place.of(it.getString(5)), Place.of(it.getString(6)), it.getString(7), it.getInt(8) == 1, it.getInt(9), it.getString(10), it.getLong(11))
    }
    fun box(id: Long) = boxes().firstOrNull { it.id == id }
    fun secret(box: Long): String = ask("SELECT secret FROM box WHERE id=?", box) { Secret.open(it.getBlob(0)) }.firstOrNull().orEmpty()
    /** Adds the mailbox, or updates it if [b] has an id. An empty [secret] keeps the stored one. */
    fun put(b: Box, secret: String): Long {
        val v = ContentValues().apply { put("address", b.address); put("name", b.name); put("label", b.label); put("user", b.user); put("incoming", "${b.incoming}"); put("outgoing", "${b.outgoing}"); put("sign", b.sign); put("push", if (b.push) 1 else 0); put("days", b.days); put("trouble", ""); if (secret.isNotEmpty()) put("secret", Secret.shut(secret)) }
        if (b.id > 0) { writableDatabase.update("box", v, "id=?", arrayOf("${b.id}")); return b.id }
        v.put("told", System.currentTimeMillis()); val id = writableDatabase.insertOrThrow("box", null, v)
        writableDatabase.insert("folder", null, ContentValues().apply { put("box", id); put("path", "\u0001out"); put("name", "Outbox"); put("role", Role.OUT.ordinal); put("opens", 1); put("mark", "/") }); return id
    }
    fun trouble(box: Long, why: String): Boolean { if (box(box)?.trouble == why) return false; run("UPDATE box SET trouble=? WHERE id=?", why, box); return true }
    fun told(box: Long, at: Long) = run("UPDATE box SET told=? WHERE id=? AND told<?", at, box, at)
    fun drop(box: Long) { for (l in ask("SELECT id FROM letter WHERE box=?", box) { it.getLong(0) }) folder(l).deleteRecursively(); run("DELETE FROM box WHERE id=?", box) }

    // ---- Folders

    private val roles = Role.entries
    fun folders(box: Long): List<Shelved> = ask("SELECT f.id, f.box, f.path, f.name, f.role, f.opens, f.valid, (SELECT COUNT(*) FROM letter l WHERE l.folder=f.id AND l.seen=0), f.mark FROM folder f WHERE f.box=? ORDER BY f.role, f.path COLLATE NOCASE", box) {
        Shelved(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), roles[it.getInt(4)], it.getInt(5) == 1, it.getLong(6), it.getInt(7), it.getString(8).firstOrNull() ?: '/')
    }
    fun folder(box: Long, role: Role) = folders(box).firstOrNull { it.role == role }
    fun shelves(box: Long, now: List<Shelf>) {
        val db = writableDatabase; db.beginTransaction(); try {
            for (s in now) {
                val v = ContentValues().apply { put("name", s.name); put("role", s.role.ordinal); put("opens", if (s.opens) 1 else 0); put("mark", s.mark.toString()) }
                if (db.update("folder", v, "box=? AND path=?", arrayOf("$box", s.path)) == 0) { v.put("box", box); v.put("path", s.path); db.insert("folder", null, v) }
            }
            val there = now.map { it.path }.toSet(); for (f in folders(box)) if (f.role != Role.OUT && f.path !in there) db.delete("folder", "id=?", arrayOf("${f.id}"))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    /** The server has renumbered the folder's messages, so the stored UIDs are invalid. */
    fun valid(folder: Long, v: Long) { run("DELETE FROM letter WHERE folder=? AND uid>0", folder); run("UPDATE folder SET valid=? WHERE id=?", v, folder) }

    // ---- Messages

    private val cols = "l.id, l.box, l.folder, f.role, l.uid, l.mid, l.refs, l.thread, l.who, l.whom, l.cc, l.bcc, l.reply, l.subject, l.brief, l.time, l.seen, l.flag, l.answered, l.forwarded, l.rank, l.files, l.here, l.trouble"
    private fun letter(c: Cursor) = Letter(c.getLong(0), c.getLong(1), c.getLong(2), roles[c.getInt(3)], c.getLong(4), c.getString(5), c.getString(6).split(' ').filter { it.isNotEmpty() }, c.getString(7), Whose.of(c.getString(8)), Whose.all(c.getString(9)), Whose.all(c.getString(10)), Whose.all(c.getString(11)), Whose.all(c.getString(12)),
        c.getString(13), c.getString(14), c.getLong(15), c.getInt(16) == 1, c.getInt(17) == 1, c.getLong(18), c.getLong(19), c.getInt(20), c.getInt(21), c.getInt(22) == 1, c.getString(23))
    private fun some(where: String, vararg a: Any, most: Int = 400) = ask("SELECT $cols FROM letter l JOIN folder f ON f.id=l.folder WHERE $where ORDER BY l.time DESC, l.id DESC LIMIT $most", *a, row = ::letter)

    /** Messages for the Hub: received ones and those not sent yet. */
    fun hub(): List<Letter> = some("f.role IN (${Role.INBOX.ordinal}, ${Role.OUT.ordinal}, ${Role.DRAFTS.ordinal})")
    /** The number of messages in each conversation, across all folders except the trash. */
    fun counts(): Map<String, Int> = ask("SELECT l.box || ' ' || l.thread, COUNT(DISTINCT l.mid) FROM letter l JOIN folder f ON f.id=l.folder WHERE f.role NOT IN (${Role.TRASH.ordinal}, ${Role.JUNK.ordinal}) GROUP BY l.box, l.thread HAVING COUNT(DISTINCT l.mid)>1") { it.getString(0) to it.getInt(1) }.toMap()
    fun at(folder: Long): List<Letter> = some("l.folder=?", folder, most = 1000)
    fun letter(id: Long): Letter? = some("l.id=?", id).firstOrNull()
    fun thread(box: Long, thread: String): List<Letter> = some("l.box=? AND l.thread=? AND f.role NOT IN (${Role.TRASH.ordinal}, ${Role.JUNK.ordinal})", box, thread).distinctBy { it.mid }
    fun named(folder: Long, uids: List<Long>): List<Letter> = if (uids.isEmpty()) emptyList() else some("l.folder=? AND l.uid IN (${uids.joinToString()})", folder)
    fun find(words: String): List<Letter> { val q = "%${words.replace("%", "").replace("_", " ")}%"; return some("f.role NOT IN (${Role.TRASH.ordinal}, ${Role.JUNK.ordinal}) AND (l.who LIKE ? OR l.whom LIKE ? OR l.subject LIKE ? OR l.body LIKE ?)", q, q, q, q, most = 200).distinctBy { it.box to it.mid } }
    /** People the user has written to or heard from, most recent first. */
    fun known(words: String): List<Whose> { val q = "%$words%"; return (some("l.whom LIKE ? AND f.role IN (${Role.SENT.ordinal}, ${Role.OUT.ordinal})", q, most = 40).flatMap { it.to + it.cc } + some("l.who LIKE ?", q, most = 40).map { it.who }).filter { it.name.contains(words, true) || it.at.contains(words, true) }.distinctBy { it.at.lowercase() } }

    fun uids(folder: Long): Map<Long, Wire.State> = ask("SELECT uid, seen, flag, answered, forwarded FROM letter WHERE folder=? AND uid>0", folder) { it.getLong(0) to Wire.State(it.getInt(1) == 1, it.getInt(2) == 1, it.getLong(3) > 0, it.getLong(4) > 0) }.toMap()
    fun state(folder: Long, uid: Long, s: Wire.State) = run("UPDATE letter SET seen=?, flag=?, answered=MAX(answered, ?), forwarded=MAX(forwarded, ?) WHERE folder=? AND uid=?", if (s.seen) 1 else 0, if (s.flag) 1 else 0, if (s.answered) 1 else 0, if (s.forwarded) 1 else 0, folder, uid)

    fun add(box: Long, folder: Long, h: Head): Long {
        val db = writableDatabase; db.beginTransaction(); try {
            // A reply without the full reference chain still joins its conversation.
            val thread = h.refs.asReversed().firstNotNullOfOrNull { r -> ask("SELECT thread FROM letter WHERE box=? AND mid=? LIMIT 1", box, r) { it.getString(0) }.firstOrNull() } ?: h.thread
            val id = db.insertWithOnConflict("letter", null, ContentValues().apply {
                put("box", box); put("folder", folder); put("uid", h.uid); put("mid", h.mid); put("refs", h.refs.joinToString(" ")); put("thread", thread); put("who", "${h.who}"); put("whom", h.to.joinToString("\n")); put("cc", h.cc.joinToString("\n")); put("bcc", h.bcc.joinToString("\n")); put("reply", h.reply.joinToString("\n"))
                put("subject", h.subject); put("time", h.time); put("seen", if (h.seen) 1 else 0); put("flag", if (h.flag) 1 else 0); put("answered", if (h.answered) 1 else 0); put("forwarded", if (h.forwarded) 1 else 0); put("rank", h.rank)
            }, SQLiteDatabase.CONFLICT_IGNORE)
            if (id > 0) { for ((words, l) in listOf(0 to h.pieces, 1 to h.texts)) for (p in l) db.insert("piece", null, ContentValues().apply { put("letter", id); put("path", p.path); put("name", p.name); put("type", p.type); put("size", p.size); put("cid", p.cid); put("words", words) }) ; count(id) }
            db.setTransactionSuccessful(); return id
        } finally { db.endTransaction() }
    }
    private fun count(id: Long) = run("UPDATE letter SET files=(SELECT COUNT(*) FROM piece WHERE letter=? AND words=0 AND cid IS NULL) WHERE id=?", id, id)
    fun texts(letter: Long): List<Piece> = ask("SELECT path, name, type, size, cid FROM piece WHERE letter=? AND words=1 ORDER BY id", letter) { Piece(it.getString(0), it.getString(1), it.getString(2), it.getLong(3), null) }
    fun say(letter: Long, text: String, html: String?) {
        run("UPDATE letter SET body=?, html=?, brief=?, here=1 WHERE id=?", text, html, text.replace(Regex("\\s+"), " ").take(240), letter)
        // A picture that the text does not show is an ordinary attachment.
        for (k in pieces(letter)) if (k.piece.cid != null && html?.contains("cid:" + k.piece.cid, true) != true) run("UPDATE piece SET cid=NULL WHERE id=?", k.id); count(letter)
    }
    private fun pieces(letter: Long) = ask("SELECT id, path, name, type, size, cid, file FROM piece WHERE letter=? AND words=0 ORDER BY id", letter) { Kept(it.getLong(0), Piece(it.getString(1), it.getString(2), it.getString(3), it.getLong(4), it.getString(5)), it.getString(6)?.let(::File)?.takeIf { f -> f.exists() }) }
    fun body(letter: Long): Body? = ask("SELECT body, html, here FROM letter WHERE id=?", letter) { if (it.getInt(2) == 1) Body(it.getString(0).orEmpty(), it.getString(1), pieces(letter)) else null }.firstOrNull()
    fun brought(piece: Long, f: File) = run("UPDATE piece SET file=?, size=? WHERE id=?", f.path, f.length(), piece)
    fun folder(letter: Long) = File(context.filesDir, "mail/$letter")

    fun seen(ids: List<Long>, yes: Boolean) = run("UPDATE letter SET seen=${if (yes) 1 else 0} WHERE id IN (${ids.joinToString()})")
    fun flag(ids: List<Long>, yes: Boolean) = run("UPDATE letter SET flag=${if (yes) 1 else 0} WHERE id IN (${ids.joinToString()})")
    fun answered(id: Long, on: Boolean) = run("UPDATE letter SET ${if (on) "forwarded" else "answered"}=? WHERE id=?", System.currentTimeMillis(), id)
    fun stuck(letter: Long, why: String) = run("UPDATE letter SET trouble=? WHERE id=?", why, letter)
    fun drop(ids: List<Long>) { if (ids.isEmpty()) return; for (i in ids) folder(i).deleteRecursively(); run("DELETE FROM letter WHERE id IN (${ids.joinToString()})") }

    // ---- Pending server actions

    class Job(val id: Long, val what: String, val data: String)
    fun jobs(box: Long): List<Job> = ask("SELECT id, what, data FROM job WHERE box=? ORDER BY id", box) { Job(it.getLong(0), it.getString(1), it.getString(2)) }
    fun job(box: Long, what: String, data: String) = run("INSERT INTO job(box, what, data) VALUES(?,?,?)", box, what, data)
    fun done(job: Long) = run("DELETE FROM job WHERE id=?", job)

    companion object {
        @Volatile private var one: Letters? = null
        fun of(c: Context): Letters = one ?: synchronized(this) { one ?: Letters(c.applicationContext).also { one = it } }
    }
}

/** Passwords are encrypted with a key that stays in the Android Keystore. */
private object Secret {
    private fun key(): SecretKey {
        val s = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (s.getKey("mail", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("mail", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()) }.generateKey()
    }
    fun shut(s: String): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); byteArrayOf(iv.size.toByte()) + iv + doFinal(s.toByteArray()) }
    fun open(b: ByteArray?): String = try { b!!; val n = b[0].toInt(); Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, n)); String(doFinal(b, 1 + n, b.size - 1 - n)) } } catch (e: Exception) { "" }
}
