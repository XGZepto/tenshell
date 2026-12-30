package dev.tenshell.texts

import android.app.Activity
import android.app.IntentService
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import com.google.android.mms.pdu.NotificationInd
import com.google.android.mms.pdu.PduHeaders
import com.google.android.mms.pdu.PduParser
import com.google.android.mms.pdu.PduPersister
import com.google.android.mms.pdu.RetrieveConf
import dev.tenshell.hub.SmsTalk
import dev.tenshell.kit.Desk
import dev.tenshell.system.TAG
import java.io.File

/** A text has come: it is ours to write down. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return
        val first = parts.firstOrNull() ?: return
        val from = first.displayOriginatingAddress ?: ""; val text = parts.joinToString("") { it.displayMessageBody ?: "" }
        val done = goAsync()
        Desk.work.execute {
            try {
                val thread = Telephony.Threads.getOrCreateThreadId(c, from)
                c.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                    put("address", from); put("body", text); put("date", System.currentTimeMillis()); put("date_sent", first.timestampMillis); put("read", 0); put("seen", 0); put("thread_id", thread); put("protocol", first.protocolIdentifier)
                })
                Told.text(c, thread)
            } catch (e: Exception) { Log.w(TAG, "text", e) } finally { done.finish() }
        }
    }
}

/** A picture message waits to be fetched. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val data = i.getByteArrayExtra("data") ?: return
        val done = goAsync()
        Desk.work.execute {
            try {
                val m = c.getSystemService(SmsManager::class.java)
                val pdu = PduParser(data, m.carrierConfigValues.getBoolean(SmsManager.MMS_CONFIG_SUPPORT_MMS_CONTENT_DISPOSITION, true)).parse()
                if (pdu is NotificationInd) {
                    val uri = PduPersister.getPduPersister(c).persist(pdu, Telephony.Mms.Inbox.CONTENT_URI, true, true, null)
                    val f = File(File(c.cacheDir, "mms").apply { mkdirs() }, "in-${ContentUris.parseId(uri)}"); f.createNewFile()
                    val at = Files.uri(f); c.grantUriPermission("com.android.phone", at, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    m.downloadMultimediaMessage(c, String(pdu.contentLocation), at, null, PendingIntent.getBroadcast(c, 0, Intent(c, SentReceiver::class.java).setAction("fetched").setData(uri).putExtra("file", f.path), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
            } catch (e: Exception) { Log.w(TAG, "mms in", e) } finally { done.finish() }
        }
    }
}

/** What became of what we sent. */
class SentReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val uri = i.data ?: return; val ok = resultCode == Activity.RESULT_OK
        val done = goAsync()
        Desk.work.execute {
            try {
                when (i.action) {
                    "sent" -> { set(c, uri, "type", if (ok) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_FAILED); if (!ok) Told.failed(c) }
                    "delivered" -> set(c, uri, "status", Telephony.Sms.STATUS_COMPLETE)
                    "mms" -> { set(c, uri, "msg_box", if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED); if (!ok) Told.failed(c) }
                    "fetched" -> if (ok) fetched(c, uri, File(i.getStringExtra("file")!!))
                }
            } catch (e: Exception) { Log.w(TAG, "sent", e) } finally { done.finish() }
        }
    }
    private fun set(c: Context, u: Uri, what: String, to: Int) = c.contentResolver.update(u, ContentValues().apply { put(what, to) }, null, null)
    private fun fetched(c: Context, note: Uri, f: File) {
        val pdu = PduParser(f.readBytes(), true).parse() as? RetrieveConf ?: return
        val uri = PduPersister.getPduPersister(c).persist(pdu, Telephony.Mms.Inbox.CONTENT_URI, true, true, null)
        c.contentResolver.update(uri, ContentValues().apply { put("date", System.currentTimeMillis() / 1000); put("read", 0); put("seen", 0); put("m_type", PduHeaders.MESSAGE_TYPE_RETRIEVE_CONF) }, null, null)
        c.contentResolver.delete(note, null, null); f.delete()
        c.contentResolver.query(uri, arrayOf("thread_id"), null, null, null)?.use { if (it.moveToFirst()) Told.text(c, it.getLong(0)) }
    }
}

/** A call refused with words. */
class RespondService : IntentService("respond") {
    @Deprecated("") override fun onHandleIntent(i: Intent?) {
        val to = i?.data?.schemeSpecificPart?.substringBefore('?') ?: return; val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        SmsTalk.to(this, listOf(to)).send(text)
    }
}
