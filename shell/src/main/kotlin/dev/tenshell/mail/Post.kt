package dev.tenshell.mail

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.tenshell.hub.Attached
import dev.tenshell.hub.Notices
import dev.tenshell.system.TAG
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.mail.Flags
import javax.mail.Message
import javax.mail.SendFailedException
import javax.mail.event.MessageChangedListener
import javax.mail.event.MessageCountAdapter
import javax.mail.event.MessageCountEvent
import org.json.JSONArray
import org.json.JSONObject

/** Syncs each mailbox with its server, waits for new mail and applies local changes on the server. */
object Post {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val store get() = Letters.of(app)
    private val men = ConcurrentHashMap<Long, Mailman>()
    private var begun = false
    /** Called on the main thread when messages arrive, change or are removed. */
    val changed = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    /** Mailboxes being synced now. */
    val busy: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    fun start(c: Context) {
        if (begun) return; begun = true; app = c.applicationContext
        Executors.newSingleThreadExecutor().execute { for (b in store.boxes()) man(b.id).wake() }
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { online = true; for (m in men.values) m.again() }
            override fun onLost(n: Network) { online = false }
        })
        alarm()
    }
    @Volatile var online = false; private set
    private fun man(box: Long) = men.getOrPut(box) { Mailman(box) }
    private fun say() { main.removeCallbacks(tell); main.postDelayed(tell, 50) }
    private val tell = Runnable { for (f in changed) f(); Notices.changed.toList().forEach { it() } }

    // A sleeping phone may miss new mail on an open connection, so the connection is checked regularly.
    private fun alarm() = app.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 15 * 60_000L, PendingIntent.getBroadcast(app, 0, Intent(app, PostReceiver::class.java), PendingIntent.FLAG_IMMUTABLE))
    fun tick(c: Context) { start(c); alarm(); if (online) for (b in men.values) b.check() }

    /** Holds a wake lock while downloading. */
    private fun <T> awake(run: () -> T): T { val w = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tenshell:mail"); w.acquire(120_000); try { return run() } finally { if (w.isHeld) w.release() } }

    // ---- Requests from the pages, from any thread

    fun added(box: Long) { men.remove(box)?.stop(); man(box).wake(); say() }
    fun gone(box: Long) { men.remove(box)?.stop(); store.drop(box); say() }
    fun refresh(box: Long? = null) { for (m in men.values) if (box == null || m.box == box) m.look() }
    /** Syncs [folder]. */
    fun look(folder: Shelved) = man(folder.box).folder(folder)

    /** A message's content, returned at once if it is stored. */
    fun read(l: Letter, got: (Body?, String?) -> Unit) = man(l.box).near {
        val b = store.body(l.id) ?: try { bring(l); store.body(l.id) } catch (e: Exception) { Log.w(TAG, "letter", e); val why = if (online) Wire.why(e) else "Not Connected"; main.post { got(null, why) }; return@near }
        main.post { got(b, null) }
    }
    fun fetch(l: Letter, k: Kept, step: (Float) -> Unit, got: (File?) -> Unit) = man(l.box).near {
        val f = try { file(l, k, step) } catch (e: Exception) { Log.w(TAG, "attachment", e); null }; main.post { got(f) }
    }
    fun search(box: Long, words: String, got: (List<Letter>?) -> Unit) = man(box).near {
        val all = try {
            store.folders(box).filter { it.role == Role.INBOX || it.role == Role.SENT || it.role == Role.ARCHIVE }.flatMap { f ->
                val u = search(f.path, words, 50); val new = u - store.named(f.id, u).map { it.uid }.toSet(); if (new.isNotEmpty()) heads(f.path, new).forEach { store.add(box, f.id, it) }; store.named(f.id, u)
            }
        } catch (e: Exception) { null }
        main.post { got(all) }
    }

    fun seen(l: List<Letter>, yes: Boolean) { val x = l.filter { it.seen != yes }; if (x.isEmpty()) return; store.seen(x.map { it.id }, yes); for (i in x) Told.gone(app, i.id); each(x, "mark") { put("flag", "seen"); put("on", yes) } }
    fun flag(l: List<Letter>, yes: Boolean) { val x = l.filter { it.flag != yes }; if (x.isEmpty()) return; store.flag(x.map { it.id }, yes); each(x, "mark") { put("flag", "flag"); put("on", yes) } }
    fun move(l: List<Letter>, to: Shelved) { val x = l.filter { it.uid > 0 && it.folder != to.id }; each(x, "move") { put("to", to.path) }; store.drop(x.map { it.id }); for (i in x) Told.gone(app, i.id) }
    /** Moves to the trash. Deletes permanently if already there or if there is no trash. */
    fun delete(l: List<Letter>) {
        for ((box, some) in l.groupBy { it.box }) { val bin = store.folder(box, Role.TRASH); val (a, b) = some.filter { it.uid > 0 }.partition { bin != null && it.folder != bin.id && it.role != Role.DRAFTS }; if (a.isNotEmpty()) each(a, "move") { put("to", bin!!.path) }; if (b.isNotEmpty()) each(b, "erase") {} }
        store.drop(l.map { it.id }); for (i in l) Told.gone(app, i.id); say()
    }
    private fun each(l: List<Letter>, what: String, more: JSONObject.() -> Unit) {
        for ((folder, some) in l.filter { it.uid > 0 }.groupBy { it.folder }) { val f = store.folders(some[0].box).first { it.id == folder }; store.job(f.box, what, JSONObject().put("path", f.path).put("uids", JSONArray(some.map { it.uid })).apply(more).toString()); man(f.box).work() }
        say()
    }

    /**
     * Sends [m] or saves it as a draft, kept locally until on the server. [was] is its old draft.
     * [answers] is replied to, or forwarded if [on]. Returns null or an error.
     */
    fun write(box: Long, m: Mime.Letter, draft: Boolean, was: Letter? = null, answers: Letter? = null, on: Boolean = false): String? {
        val f = store.folder(box, if (draft) Role.DRAFTS else Role.OUT) ?: return "Not Connected"
        val mime = try { Mime.write(m) } catch (e: Exception) { Log.w(TAG, "write", e); return "An attachment can't be read" }
        val h = Mime.head(mime, -System.currentTimeMillis()); val id = store.add(box, f.id, Head(h.uid, h.mid, h.refs, h.who, h.to, h.cc, h.bcc, h.reply, h.subject, m.time, true, false, false, false, h.rank, h.size, h.pieces, h.texts)); if (id < 0) return "Not kept"
        val dir = store.folder(id).apply { mkdirs() }
        try {
            File(dir, "letter.eml").outputStream().buffered().use { mime.writeTo(it) }
            store.say(id, m.text, m.html); for (k in store.body(id)!!.pieces) keep(id, k, Mime.part(mime, k.piece.path)) {}
        } catch (e: Exception) { Log.w(TAG, "write", e); store.drop(listOf(id)); return "An attachment can't be read" }
        store.job(box, if (draft) "draft" else "send", JSONObject().put("letter", id).apply { answers?.takeIf { it.uid > 0 }?.let { a -> put("answers", a.id); put("uid", a.uid); put("path", store.folders(a.box).first { it.id == a.folder }.path); put("abox", a.box); put("on", on) } }.toString())
        if (!draft && answers != null) store.answered(answers.id, on)
        if (was != null) { if (was.uid > 0) each(listOf(was), "erase") {}; store.drop(listOf(was.id)) }
        man(box).work(); say(); return null
    }
    /** Retries a message that could not be sent. */
    fun again(l: Letter) { store.stuck(l.id, ""); store.job(l.box, "send", JSONObject().put("letter", l.id).toString()); man(l.box).work(); say() }

    private fun Wire.message(l: Letter): Message = if (l.uid < 0) Mime.read(File(store.folder(l.id), "letter.eml")) else find(store.folders(l.box).first { it.id == l.folder }.path, l.uid) ?: throw javax.mail.MessageRemovedException()
    private fun Wire.bring(l: Letter) = say(l.id, message(l))
    private fun say(id: Long, m: Message) {
        val t = store.texts(id).map { it.type to Mime.words(Mime.part(m, it.path)) }; val look = t.any { it.first == "text/html" }
        val html = if (look) t.joinToString("<br>") { (type, s) -> if (type == "text/html") s else Mime.html(s) } else null
        store.say(id, t.joinToString("\n\n") { (type, s) -> if (type == "text/html") Mime.plain(s) else s.replace("\r\n", "\n").trim() }, html)
    }
    private fun Wire.file(l: Letter, k: Kept, step: (Float) -> Unit): File = store.body(l.id)?.pieces?.firstOrNull { it.id == k.id }?.file ?: keep(l.id, k, Mime.part(message(l), k.piece.path), step)
    private fun keep(letter: Long, k: Kept, p: javax.mail.Part, step: (Float) -> Unit): File {
        val end = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(k.piece.type); val name = k.piece.name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), " ").trim('.', ' ').ifEmpty { "File" }.takeLast(120).let { if ('.' in it || end == null) it else "$it.$end" }
        val f = File(File(store.folder(letter), "${k.id}").apply { mkdirs() }, name); val part = File(f.path + ".part"); var done = 0L; val b = ByteArray(32768)
        p.inputStream.use { i -> part.outputStream().use { o -> while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); done += n; if (k.piece.size > 0) { val at = (done.toFloat() / k.piece.size).coerceIn(0f, 1f); main.post { step(at) } } } } }
        part.renameTo(f); store.brought(k.id, f); return f
    }

    /**
     * One mailbox's workers: one for pending jobs, one for quick requests and one connection that waits
     * for new mail.
     */
    private class Mailman(val box: Long) {
        private val far = ScheduledThreadPoolExecutor(1); private val close = ScheduledThreadPoolExecutor(1)
        private var wires = arrayOfNulls<Wire>(2)
        private var watch: Watch? = null
        @Volatile private var over = false
        private var wait = 15L

        private fun wire(n: Int): Wire = wires[n] ?: store.box(box)!!.let { b -> Wire.to(app, b.user, store.secret(box), b.incoming, b.outgoing) }.also { wires[n] = it }
        /** Retries once on a new connection if the old one has dropped. A server that can't be reached is not tried twice. */
        private fun <T> on(n: Int, run: Wire.() -> T): T { val kept = wires[n] != null; return try { wire(n).run() } catch (e: Exception) {
            wires[n]?.close(); wires[n] = null
            if (!kept || e is javax.mail.AuthenticationFailedException || e is SendFailedException || e is javax.mail.MessageRemovedException || over || !online) throw e
            wire(n).run()
        } }
        private var shut = arrayOfNulls<java.util.concurrent.ScheduledFuture<*>>(2)
        private fun rest(n: Int) { shut[n]?.cancel(false); shut[n] = (if (n == 0) far else close).schedule({ wires[n]?.close(); wires[n] = null }, 90, TimeUnit.SECONDS) }

        fun near(run: Wire.() -> Unit) { if (!over) close.execute { try { awake { on(1, run) } } catch (e: Exception) { Log.w(TAG, "mail", e) }; rest(1) } }
        fun stop() { over = true; watch?.end(); far.shutdown(); close.shutdown(); Thread { for (w in wires) w?.close() }.start(); men.remove(box, this) }
        fun wake() { watch = Watch().also { it.start() }; look() }
        /** After a change of network. The waiting connection syncs when it is back. */
        fun again() { wait = 15L; watch?.again(); if (store.box(box)?.push != true) look() }
        /** The regular check. A mailbox with a working connection hears of new mail by itself, so it is synced only now and then. */
        fun check() { if (store.box(box)?.push != true || SystemClock.elapsedRealtime() - synced > 2 * 3_600_000L) look(); watch?.test() }
        @Volatile private var synced = 0L
        /** Keeps the phone awake while the waiting connection is tested and replaced. */
        private val hold = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tenshell:mail line").apply { setReferenceCounted(false) }
        fun look() { do_("inbox") { sync() } }
        fun work() { do_("jobs") { jobs() } }
        fun folder(f: Shelved) = do_("folder ${f.id}") { folder(this, f) }

        private val asked = ConcurrentHashMap.newKeySet<String>()
        private fun do_(what: String, run: Wire.() -> Unit) {
            if (over || !asked.add(what)) return
            far.execute {
                asked -= what; busy += box; say()
                try { awake { on(0) { jobs(); run() } }; wait = 15L; if (what == "inbox") synced = SystemClock.elapsedRealtime(); if (store.trouble(box, "")) say() } catch (e: Exception) {
                    Log.w(TAG, "mail $what: $e"); val why = Wire.why(e)
                    if (online && !over) { if (why != "Not Connected") store.trouble(box, why); if (why != "Password Required") { far.schedule({ do_(what, run) }, wait, TimeUnit.SECONDS); wait = minOf(wait * 2, 900) } }
                } finally { busy -= box; say(); rest(0); if (what == "inbox") hold.release() }
            }
        }

        private fun Wire.sync() {
            var f = store.folders(box)
            if (f.none { it.role == Role.INBOX } || SystemClock.elapsedRealtime() - listed > 6 * 3_600_000L) { store.shelves(box, shelves()); listed = SystemClock.elapsedRealtime(); f = store.folders(box) }
            f.firstOrNull { it.role == Role.INBOX }?.let { folder(this, it) }
            if (SystemClock.elapsedRealtime() - others > 30 * 60_000L) { others = SystemClock.elapsedRealtime(); for (r in listOf(Role.DRAFTS, Role.SENT)) f.firstOrNull { it.role == r }?.let { folder(this, it) } }
        }
        private var listed = -1e9.toLong(); private var others = -1e9.toLong()

        private fun folder(w: Wire, f: Shelved) = with(w) {
            if (f.role == Role.OUT || !f.opens) return@with
            val b = store.box(box) ?: return@with
            val v = folder(f.path).uidValidity; if (v != f.valid) store.valid(f.id, v)
            val there = list(f.path, if (b.days == 0) 0 else System.currentTimeMillis() - b.days * 86_400_000L, 500).ifEmpty { list(f.path, 0, 25) }
            val here = store.uids(f.id)
            store.drop(store.named(f.id, (here.keys - there.keys).toList()).map { it.id })
            for ((u, s) in there) here[u]?.let { h -> if (h.seen != s.seen || h.flag != s.flag || h.answered != s.answered || h.forwarded != s.forwarded) { store.state(f.id, u, s); if (s.seen) store.named(f.id, listOf(u)).forEach { Told.gone(app, it.id) } } }
            // Newest first, in small batches that are shown as they arrive.
            for (some in (there.keys - here.keys).sortedDescending().chunked(25)) { for (h in heads(f.path, some)) store.add(box, f.id, h); say() }
            if (f.role == Role.INBOX) {
                val new = store.at(f.id)
                for (l in new.take(40)) if (!l.here && l.size() < 400_000) try { bring(l) } catch (e: Exception) { if (e !is javax.mail.MessageRemovedException) Log.w(TAG, "letter ${l.uid}", e); if (!folder(f.path).isOpen) throw e }
                val fresh = new.filter { !it.seen && it.time > b.told }; if (fresh.isNotEmpty()) { for (l in fresh.take(8).reversed()) store.letter(l.id)?.let { Told.letter(app, b, it) }; store.told(box, fresh.maxOf { it.time }) }
            }
            say()
        }
        private fun Letter.size() = store.texts(id).sumOf { it.size }

        private fun Wire.jobs() {
            for (j in store.jobs(box)) {
                val d = JSONObject(j.data)
                try {
                    val uids = d.optJSONArray("uids")?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty()
                    when (j.what) {
                        "mark" -> mark(d.getString("path"), uids, Flags(if (d.getString("flag") == "seen") Flags.Flag.SEEN else Flags.Flag.FLAGGED), d.getBoolean("on"))
                        "move" -> move(d.getString("path"), uids, d.getString("to"))
                        "erase" -> erase(d.getString("path"), uids)
                        "draft" -> { val id = d.getLong("letter"); val l = store.letter(id); val f = File(store.folder(id), "letter.eml"); if (l != null && f.exists()) { val to = store.folder(box, Role.DRAFTS)!!; add(to.path, Mime.read(f), Flags(Flags.Flag.DRAFT).apply { add(Flags.Flag.SEEN) }); store.drop(listOf(id)); folder(this, to) } }
                        "send" -> send(d)
                    }
                    store.done(j.id)
                } catch (e: Exception) {
                    if (Wire.never(e)) { store.stuck(d.optLong("letter"), "Not Sent"); store.done(j.id); say(); Told.failed(app) }
                    // A command that the server rejects is not retried.
                    else if (generateSequence<Throwable>(e) { it.cause }.any { it is com.sun.mail.iap.CommandFailedException || it is com.sun.mail.iap.BadCommandException } || e is javax.mail.FolderNotFoundException) { Log.w(TAG, "job ${j.what}", e); store.done(j.id) }
                    else throw e
                }
            }
        }
        private fun Wire.send(d: JSONObject) {
            val id = d.getLong("letter"); store.letter(id) ?: return; val m = Mime.read(File(store.folder(id), "letter.eml"))
            send(m)
            // The message is sent. Nothing after this may send it again.
            val sent = store.folder(box, Role.SENT); store.drop(listOf(id)); say()
            try {
                if (sent != null) { if (!store.box(box)!!.incoming.host.contains("gmail", true) && !store.box(box)!!.incoming.host.contains("googlemail", true)) add(sent.path, m, Flags(Flags.Flag.SEEN)); folder(this, sent) }
                if (d.has("uid") && d.getLong("abox") == box) mark(d.getString("path"), listOf(d.getLong("uid")), if (d.getBoolean("on")) Flags("\$Forwarded") else Flags(Flags.Flag.ANSWERED), true)
            } catch (e: Exception) { Log.w(TAG, "sent", e) }
        }

        /** Waits at the inbox until the server reports a change. */
        private inner class Watch : Thread("mail $box") {
            private var line: Wire? = null; private val lock = Object(); private var pause = 15_000L
            @Volatile private var in_: com.sun.mail.imap.IMAPFolder? = null
            override fun run() {
                while (!over) {
                    val b = store.box(box) ?: return
                    if (!b.push || !online || b.trouble == "Password Required") { nap(3_600_000); continue }
                    var up = false
                    try {
                        val w = Wire.to(app, b.user, store.secret(box), b.incoming, b.outgoing, true); line = w; val f = w.folder("INBOX"); in_ = f
                        f.addMessageCountListener(object : MessageCountAdapter() { override fun messagesAdded(e: MessageCountEvent) = look(); override fun messagesRemoved(e: MessageCountEvent) = look() })
                        f.addMessageChangedListener(MessageChangedListener { look() }); look(); pause = 15_000L; up = true
                        while (!over && f.isOpen) f.idle(true)
                    } catch (e: Exception) { if (!over) Log.w(TAG, "mail watch: $e"); if (!up) hold.release() } finally { in_ = null; line?.close() }
                    if (!over) { nap(pause); pause = minOf(pause * 2, 900_000) }
                }
            }
            private var hurry = false
            private fun nap(ms: Long) = synchronized(lock) { try { if (!hurry) lock.wait(ms) } catch (e: InterruptedException) {}; hurry = false }
            private fun hurry() = synchronized(lock) { hurry = true; lock.notifyAll() }
            /** Tests the connection and replaces it if it is dead. */
            fun test() {
                hold.acquire(20_000); val f = in_ ?: return hurry()
                val late = close.schedule({ hurry(); line?.close() }, 10, TimeUnit.SECONDS)
                Thread { try { f.doCommand { p -> p.simpleCommand("NOOP", null); null }; if (late.cancel(false)) hold.release() } catch (e: Exception) { late.cancel(false); hurry(); line?.close() } }.start()
            }
            fun again() { pause = 15_000L; if (in_ != null) Thread { line?.close() }.start(); hurry() }
            fun end() { Thread { line?.close() }.start(); synchronized(lock) { lock.notifyAll() } }
        }
    }
}

class PostReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { when (i.action) { null -> Post.tick(c); else -> Told.act(c, i, goAsync()) } } }
