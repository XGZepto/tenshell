package dev.tenshell.mail

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.text.InputType
import dev.tenshell.hub.HubItems
import dev.tenshell.kit.Act
import dev.tenshell.kit.Button
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Part
import dev.tenshell.system.Go
import dev.tenshell.ui.Look

/** The user's mailboxes. */
class AccountsPage(context: Context) : ListPage(context) {
    override val name = "Email Accounts"
    override val searches get() = false
    override val empty get() = "No accounts"
    private var all = listOf<Box>()
    private val watch = { load() }
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Add Account", "plus") { pages.push(AddPage(context)) } } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Post.changed += watch }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Post.changed -= watch }
    override fun came() { load() }
    private fun load() { Desk.work.execute { val l = Letters.of(context).boxes(); post { all = l; show(l.map { b -> Item("box${b.id}", "envelope-fill", HubItems.GOLD, b.label, b.trouble.let { if (it.isEmpty()) b.address else "Not Connected".let { n -> if (b.trouble == n) n else "$n - ${b.trouble}" } }, ticks = false, alert = b.trouble.isNotEmpty(), held = { acts(b) }) { pages.push(AccountPage(context, b)) } }) } } }
    private fun acts(b: Box) = listOf(Act("Edit", "pencil-simple") { pages.push(AccountPage(context, b)) }, Act("Refresh", "refresh") { Post.refresh(b.id) }, Act("Delete", "trash", "Del", last = true) { gone(this, b) {} })
    override fun acts() = listOf(Act("Add Account", "plus", "A") { pages.push(AddPage(context)) })
    companion object {
        fun gone(p: dev.tenshell.kit.Page, b: Box, then: () -> Unit) = p.pages.dialog.ask("Delete ${b.label} account?", "Any messages from this account will be removed from your device.", Act("Cancel") {}, Act("Delete") { Desk.work.execute { Post.gone(b.id) }; then() })
    }
}

/** A spinning progress indicator with a label. */
private class Busy(private val words: String) : Part() {
    override val tall = 200f
    override fun step(now: Long) = true
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val t = SystemClock.uptimeMillis() % 1000 / 1000f; p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = form.colors.bandRule; c.drawCircle(360f, y + 80f, 40f, p)
        p.color = Look.ACCENT; c.drawArc(320f, y + 40f, 400f, y + 120f, t * 360f, 90f, false, p); p.style = Paint.Style.FILL; ink.color = form.colors.text; c.drawText(words, 360f, y + 172f, ink)
    }
    private companion object { val ink = Look.text(27.7f, Look.regular, 0, Paint.Align.CENTER) }
}

private fun Named.mail() = apply { field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
private fun Named.code() = apply { field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
private fun Named.number() = apply { field.inputType = InputType.TYPE_CLASS_NUMBER }

/** The new mailbox now appears in the Hub. If this page was opened from outside, go to the Hub. */
private fun added(p: FormPage) { if (p.pages.first !== p) { p.pages.pop(); return }; if ((p.context as? MailActivity)?.ready() == true) return; p.context.startActivity(dev.tenshell.system.homeIntent(p.context).putExtra("talk", "mail"), Go.plain()); p.pages.out() }

/** BlackBerry 10's "Add Account" page with the email address, password and account name. */
class AddPage(context: Context) : FormPage(context) {
    private enum class At { ADDRESS, PASSWORD, BUSY, NAMES }
    private var at = At.ADDRESS
    override val name = "Add Account"
    override val accept get() = if (at == At.NAMES) "Done" else "Next"
    private val address = Named(context, "Email Address") { invalidate() }.mail(); private val secret = Named(context, "Password", secret = true) { invalidate() }
    private var label: Named? = null; private var me: Named? = null
    private var found: Found? = null; private var why: String? = null; private var turn = 0
    override val ready get() = when (at) { At.ADDRESS -> Whose.good(address.words); At.PASSWORD -> secret.field.text.isNotEmpty(); At.BUSY -> false; At.NAMES -> true }
    init { foot.visibility = INVISIBLE; edge() }
    override val bottomEdge get() = H - lift
    override fun came() { address.done = { if (ready) save() }; secret.done = { if (ready) save() }; turn(At.ADDRESS)
        Desk.work.execute { val have = Letters.of(context).boxes().map { it.address.lowercase() }; val l = Google.all(context).filter { it.lowercase() !in have }; if (l.isNotEmpty()) post { ours = l; if (at == At.ADDRESS) turn(At.ADDRESS) } }
    }

    private fun turn(to: At) {
        at = to; parts.clear(); why?.let { parts += Note(it, true) }
        when (to) {
            At.ADDRESS -> { parts += address; parts += Gap(20f); for (g in ours) { parts += Button(g) { google(g) }; parts += Gap(12f) }; parts += Button("Advanced") { manual() } }
            At.PASSWORD -> { parts += Note(address.words); parts += secret; parts += Gap(20f); (found?.page ?: Finder.page(address.words))?.let { u -> parts += Button("Get an App Password") { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)), Go.plain()) } catch (e: Exception) { pages.toast.say("No browser") } }; parts += Gap(12f) }; parts += Button("Advanced") { manual() } }
            At.BUSY -> parts += Busy("Looking up connection information")
            At.NAMES -> { parts += label!!; parts += me!! }
        }
        arrange(); when (to) { At.ADDRESS -> stand(address.field); At.PASSWORD -> stand(secret.field); At.NAMES -> stand(me!!.field); At.BUSY -> pages.requestFocus() }
    }
    /** The phone's Google accounts that have no mailbox here yet. */
    private var ours = listOf<String>(); private var key = ""
    private fun google(at: String) {
        address.field.setText(at); val n = ++turn; why = null; turn(At.BUSY); val a = context as? android.app.Activity
        Thread {
            val f = Finder.find("x@gmail.com")!!.let { Found(it.incoming, it.outgoing, at, page = it.page) }
            val good = a != null && Google.ask(a, at) != null && try { Wire.to(context, at, Google.SIGN, f.incoming, f.outgoing).use { it.check() }; true } catch (e: Exception) { android.util.Log.w(dev.tenshell.system.TAG, "account", e); false }
            // Without a Google token, an app password also works.
            post { if (n == turn) { found = f; if (good) { key = Google.SIGN; names() } else turn(At.PASSWORD) } }
        }.start()
    }
    private fun names() { val d = address.words.substringAfter('@').substringBefore('.').replaceFirstChar { it.uppercase() }; label = Named(context, "Description", d); me = Named(context, "Your Name", me?.words.orEmpty()); turn(At.NAMES) }
    private fun manual() = pages.swap(AccountPage(context, null, address.words, secret.field.text.toString(), found))

    override fun save() {
        when (at) {
            At.ADDRESS -> { why = null; turn(At.PASSWORD) }
            At.PASSWORD -> look()
            At.BUSY -> {}
            At.NAMES -> {
                val f = found!!; val b = Box(0, address.words, me!!.words, label!!.words.ifEmpty { address.words }, f.user, f.incoming, f.outgoing, "", true, 30, "", 0); val s = key
                Desk.work.execute { val id = Letters.of(context).put(b, s); Post.added(id); post { pages.toast.say("Your ${b.label} account was added."); added(this) } }
            }
        }
    }
    private fun look() {
        val a = address.words; val s = secret.field.text.toString(); val n = ++turn; why = null; turn(At.BUSY)
        Thread {
            var no: String? = null; var f = found?.takeIf { it.user == a } ?: Finder.find(a)
            if (f == null) no = "Server Not Found" else if (f.closed) no = "Microsoft accounts can't be added"
            else try { Wire(f.user, s, f.incoming, f.outgoing).use { it.check() } } catch (e: Exception) {
                android.util.Log.w(dev.tenshell.system.TAG, "account", e); no = Wire.why(e)
                val short = a.substringBefore('@'); if (!f!!.sure && no == "Password Required") try { Wire(short, s, f.incoming, f.outgoing).use { it.check() }; f = Found(f.incoming, f.outgoing, short, false); no = null } catch (e: Exception) {}
            }
            post {
                if (n != turn) return@post
                found = f; if (no != null) { why = if (no == "Password Required") "The email address or password is not right" else no; turn(At.PASSWORD) }
                else { key = s; names() }
            }
        }.start()
    }
    override fun shut(): Boolean = when (at) { At.ADDRESS -> false; At.NAMES, At.PASSWORD -> { why = null; turn(if (at == At.NAMES) At.PASSWORD else At.ADDRESS); true }; At.BUSY -> { turn++; turn(At.PASSWORD); true } }
    override fun cancel() { turn++; if (pages.first === this) pages.out() else pages.pop() }
}

/** All settings of a mailbox, for adding a new one or editing it. */
class AccountPage(context: Context, private val b: Box?, at: String = "", secret: String = "", f: Found? = null) : FormPage(context) {
    override val name = if (b == null) "Add Account" else "Edit Account"
    override val accept get() = if (b == null) "Done" else "Save"
    private var touched = false; private var busy = false; private var whyNot: String? = null
    private fun touch() { touched = true; invalidate() }
    private val d = at.substringAfter('@', "")
    private val i = b?.incoming ?: f?.incoming ?: Place(if (d.isEmpty()) "" else "imap.$d", 993, Safe.TLS); private val o = b?.outgoing ?: f?.outgoing ?: Place(if (d.isEmpty()) "" else "smtp.$d", 465, Safe.TLS)
    private val label = Named(context, "Description", b?.label ?: d.substringBefore('.').replaceFirstChar { it.uppercase() }) { touch() }
    private val me = Named(context, "Your Name", b?.name.orEmpty()) { touch() }
    private val address = Named(context, "Email Address", b?.address ?: at) { touch() }.mail()
    private val user = Named(context, "Username", b?.user ?: f?.user ?: at) { touch() }.mail()
    private val pass = Named(context, if (b == null) "Password" else "Update Password", secret, true) { touch() }
    private val server = Named(context, "Server Address", i.host) { touch() }.code(); private val port = Named(context, "Port", "${i.port}") { touch() }.number()
    private var safe = i.safe; private val how = Choice("Encryption", Safe.entries.map { it.words }, i.safe.ordinal) { safe = Safe.entries[it]; set(port, if (safe == Safe.TLS) 993 else 143); touch() }
    private val out = Named(context, "SMTP Server Address", o.host) { touch() }.code(); private val gate = Named(context, "SMTP Port", "${o.port}") { touch() }.number()
    private var close = o.safe; private val with = Choice("SMTP Encryption", Safe.entries.map { it.words }, o.safe.ordinal) { close = Safe.entries[it]; set(gate, when (close) { Safe.TLS -> 465; Safe.START -> 587; Safe.NONE -> 25 }); touch() }
    private val push = Switch("Use push if supported", b?.push ?: true) { touch() }
    private var days = b?.days ?: 30; private val span = Choice("Sync Timeframe", SPANS.map { it.second }, SPANS.indexOfFirst { it.first == days }.coerceAtLeast(0)) { days = SPANS[it].first; touch() }
    private val sign = Named(context, "Signature", b?.sign.orEmpty().replace('\n', ' ')) { touch() }
    private fun set(n: Named, port: Int) { if (n.words.toIntOrNull() in listOf(993, 143, 465, 587, 25, null)) n.field.setText("$port") }
    override val ready get() = !busy && Whose.good(address.words) && server.words.isNotEmpty() && out.words.isNotEmpty() && (port.words.toIntOrNull() ?: 0) in 1..65535 && (gate.words.toIntOrNull() ?: 0) in 1..65535 && (b != null || pass.field.text.isNotEmpty())
    override val changed get() = touched && !busy

    init { foot.visibility = INVISIBLE; edge() }
    override val bottomEdge get() = H - lift
    override fun acts() = if (b == null) emptyList() else listOf(Act("Refresh", "refresh") { Post.refresh(b.id) }, Act("Delete", "trash", "Del", last = true) { AccountsPage.gone(this, b) { pages.pop() } })
    override fun came() { if (parts.isEmpty()) { lay(); if (b == null) stand(if (at0.isEmpty()) address.field else pass.field) } }
    private val at0 = at
    private fun lay() {
        parts.clear(); if (busy) { parts += Busy("Saving and verifying your settings"); arrange(); return }
        whyNot?.let { parts += Note(it, true) }
        parts += listOf(label, me, address, user, pass, server, port, how, out, gate, with, push, span, sign)
        if (b != null) { parts += Gap(20f); parts += Button("Delete Account") { AccountsPage.gone(this, b) { pages.pop() } } }; parts += Gap(20f); arrange()
    }
    override fun save() {
        val n = Box(b?.id ?: 0, address.words, me.words, label.words.ifEmpty { address.words }, user.words.ifEmpty { address.words }, Place(server.words, port.words.toInt(), safe), Place(out.words, gate.words.toInt(), close), sign.words, push.on, days, "", b?.told ?: 0); val s = pass.field.text.toString()
        busy = true; lay(); pages.requestFocus()
        Thread {
            val no = try { Wire.to(context, n.user, s.ifEmpty { Letters.of(context).secret(n.id) }, n.incoming, n.outgoing).use { it.check() }; null } catch (e: Exception) { android.util.Log.w(dev.tenshell.system.TAG, "account", e); Wire.why(e) }
            fun keep() = Desk.work.execute { val id = Letters.of(context).put(n, s); Post.added(id); post { pages.toast.say(if (b == null) "Your ${n.label} account was added." else "Saved"); added(this) } }
            post { if (no == null) keep() else { busy = false; whyNot = if (no == "Password Required") "The username or password is not right" else no; lay(); pages.dialog.ask(whyNot!!, "Save it anyway?", Act("Cancel") {}, Act("Save") { keep() }) } }
        }.start()
    }
    private companion object { val SPANS = listOf(14 to "2 Weeks", 30 to "1 Month", 90 to "3 Months", 180 to "6 Months", 365 to "1 Year", 0 to "Forever") }
}
