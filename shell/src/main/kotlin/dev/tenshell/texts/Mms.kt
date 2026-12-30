package dev.tenshell.texts

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import com.google.android.mms.ContentType
import com.google.android.mms.pdu.CharacterSets
import com.google.android.mms.pdu.EncodedStringValue
import com.google.android.mms.pdu.PduBody
import com.google.android.mms.pdu.PduComposer
import com.google.android.mms.pdu.PduHeaders
import com.google.android.mms.pdu.PduPart
import com.google.android.mms.pdu.PduPersister
import com.google.android.mms.pdu.SendReq
import dev.tenshell.hub.Attached
import dev.tenshell.hub.Bit
import dev.tenshell.hub.Line
import dev.tenshell.hub.People
import dev.tenshell.hub.State
import dev.tenshell.system.TAG
import java.io.ByteArrayOutputStream
import java.io.File

/** Picture messages and messages to several. Their ids are given as negative ones. */
object Mms {
    fun lines(c: Context, thread: Long, limit: Int = 100): List<Line> {
        val list = ArrayList<Line>()
        c.contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "date", "msg_box", "m_type", "read"), "thread_id=$thread AND msg_box!=3 AND m_type IN (128,130,132)", null, "date DESC LIMIT $limit")?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0); val box = q.getInt(2); val mine = box != Telephony.Mms.MESSAGE_BOX_INBOX
                var text = ""; val bits = ArrayList<Bit>()
                c.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text", "name", "cl"), "mid=$id", null, "seq")?.use { p ->
                    while (p.moveToNext()) {
                        val type = p.getString(1).orEmpty()
                        when {
                            type == "text/plain" -> text += (if (text.isEmpty()) "" else "\n") + p.getString(2).orEmpty()
                            type != "application/smil" -> bits += Bit(ContentUris.withAppendedId(Uri.parse("content://mms/part"), p.getLong(0)), type, p.getString(3) ?: p.getString(4) ?: "File")
                        }
                    }
                }
                val from = if (mine) "" else c.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type=${PduHeaders.FROM}", null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                val waits = q.getInt(3) == PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND
                list += Line(-id, mine, if (mine) "" else People.name(c, from), text, q.getLong(1) * 1000,
                    if (!mine) State.NONE else when (box) { Telephony.Mms.MESSAGE_BOX_OUTBOX -> State.SENDING; Telephony.Mms.MESSAGE_BOX_FAILED -> State.FAILED; else -> State.SENT }, bits, if (mine) null else People.of(c, from)?.face, !mine && q.getInt(4) == 0, waits)
            }
        }
        return list
    }

    fun last(c: Context, thread: Long) = lines(c, thread, 1).firstOrNull()

    fun send(c: Context, thread: Long, to: List<String>, text: String, files: List<Uri>): String? {
        return try {
        val m = c.getSystemService(SmsManager::class.java); val config = m.carrierConfigValues
        val body = PduBody()
        val most = config.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 300 * 1024) - 4096 - text.length * 3
        // What cannot be made smaller first; the pictures share what is left.
        val kinds = files.map { Attached.of(c, it) }; val whole = kinds.map { if (it.picture) null else c.contentResolver.openInputStream(it.at)!!.use { s -> s.readBytes() } }
        val left = most - whole.sumOf { it?.size ?: 0 }; if (left < 0) return "Too large to send"
        val share = left / maxOf(1, whole.count { it == null })
        for ((n, b) in kinds.withIndex()) body.addPart(PduPart().apply {
            val name = if (whole[n] == null) "picture$n.jpg" else b.name
            contentType = (if (whole[n] == null) ContentType.IMAGE_JPEG else b.type).toByteArray(); contentLocation = name.toByteArray(); contentId = "part$n".toByteArray(); this.name = name.toByteArray()
            data = whole[n] ?: small(c, b.at, share)
        })
        if (text.isNotEmpty()) body.addPart(PduPart().apply { charset = CharacterSets.UTF_8; contentType = ContentType.TEXT_PLAIN.toByteArray(); contentLocation = "text.txt".toByteArray(); contentId = "text".toByteArray(); data = text.toByteArray() })
        val q = SendReq().apply {
            for (n in to) addTo(EncodedStringValue(n))
            this.body = body; date = System.currentTimeMillis() / 1000; expiry = 7 * 24 * 3600; priority = PduHeaders.PRIORITY_NORMAL
            deliveryReport = PduHeaders.VALUE_NO; readReport = PduHeaders.VALUE_NO; messageClass = PduHeaders.MESSAGE_CLASS_PERSONAL_STR.toByteArray()
            messageSize = body.let { b -> (0 until b.partsNum).sumOf { b.getPart(it).data.size.toLong() } }
        }
        val uri = PduPersister.getPduPersister(c).persist(q, Telephony.Mms.Outbox.CONTENT_URI, true, true, null)
        val f = File(File(c.cacheDir, "mms").apply { mkdirs() }, "out-${ContentUris.parseId(uri)}"); f.writeBytes(PduComposer(c, q).make())
        val at = Files.uri(f)
        c.grantUriPermission("com.android.phone", at, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        m.sendMultimediaMessage(c, at, null, null, PendingIntent.getBroadcast(c, 0, Intent(c, SentReceiver::class.java).setAction("mms").setData(uri), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        null
    } catch (e: Exception) { Log.w(TAG, "mms", e); "Not sent" }
    }

    /** Asked for, and the network did not give them. */
    private val missed = java.util.Collections.synchronizedSet(HashSet<Long>())
    fun miss(id: Long) { missed += id; android.os.Handler(android.os.Looper.getMainLooper()).post { dev.tenshell.hub.Notices.changed.toList().forEach { it() } } }
    fun missedNow(): Set<Long> = synchronized(missed) { missed.toSet().also { missed.clear() } }

    /** Asks the network again for one it still keeps. */
    fun fetch(c: Context, id: Long) {
        val uri = ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, id)
        val from = c.contentResolver.query(uri, arrayOf("ct_l"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return miss(id)
        val f = File(File(c.cacheDir, "mms").apply { mkdirs() }, "in-$id"); f.createNewFile(); val at = Files.uri(f)
        c.grantUriPermission("com.android.phone", at, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        c.getSystemService(SmsManager::class.java).downloadMultimediaMessage(c, from, at, null, PendingIntent.getBroadcast(c, 0, Intent(c, SentReceiver::class.java).setAction("fetched").setData(uri).putExtra("file", f.path), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** The picture, made to fit what the network takes. */
    private fun small(c: Context, u: Uri, most: Int): ByteArray {
        val all = c.contentResolver.openInputStream(u)!!.use { it.readBytes() }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(all, 0, all.size, size)
        var side = 1600
        while (true) {
            var step = 1; while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= side) step *= 2
            val b = BitmapFactory.decodeByteArray(all, 0, all.size, BitmapFactory.Options().apply { inSampleSize = step }); val k = minOf(1f, side.toFloat() / maxOf(b.width, b.height))
            val out = ByteArrayOutputStream(); Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true).compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (out.size() <= most || side < 320) return out.toByteArray()
            side = side * 3 / 4
        }
    }
}
