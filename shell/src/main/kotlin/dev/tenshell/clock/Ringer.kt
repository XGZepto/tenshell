package dev.tenshell.clock

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.UserManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.tenshell.R
import dev.tenshell.ui.Look
import java.io.File

/** Gets the alarm times from Android, the buttons of the notifications, and news of a restart or a new time. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // Keeps the phone awake until the service has started.
        c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tenshell:clock").acquire(10_000)
        try {
            when (i.action) {
                Clock.FIRE -> due(c)
                Clock.TIMER -> { Timer.fire(c); Ringer.look(c) }
                DISMISS -> { Alarms.dismiss(c); Ringer.look(c) }
                SNOOZE -> { Alarms.snooze(c); Ringer.look(c) }
                QUIET -> { Timer.quiet(c); Ringer.look(c) }
                MORE -> { Timer.quiet(c, 60_000); Ringer.look(c) }
                PAUSE -> if (Timer.runs(c)) Timer.pause(c) else Timer.start(c)
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> { due(c); Alarms.again(c) }
                // After a restart or an update the times have to be set again.
                else -> { due(c); Timer.fire(c); Ringer.look(c) }
            }
        } catch (e: RuntimeException) { Log.e("tenshell", "clock ${i.action}", e) }
    }
    private fun due(c: Context) { Ringer.missed(c, Alarms.fire(c)); Ringer.look(c) }
    companion object { const val DISMISS = "dev.tenshell.clock.DISMISS"; const val SNOOZE = "dev.tenshell.clock.SNOOZE"; const val QUIET = "dev.tenshell.clock.QUIET"; const val MORE = "dev.tenshell.clock.MORE"; const val PAUSE = "dev.tenshell.clock.PAUSE" }
}

/** Plays the alarm and shows its notification, which the shell turns into a card or the bedside clock. */
class Ringer : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null; private var beeps: ToneGenerator? = null; private var screen: PowerManager.WakeLock? = null; private var focus: AudioFocusRequest? = null
    private var now: Any? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        channels(this)
        val alarms = Alarms.ringing(this); val timer = Timer.rings(this)
        startForeground(RING, if (alarms.isNotEmpty()) ring(this, alarms) else if (timer) done(this) else ring(this, emptyList()), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (alarms.isEmpty() && !timer) { end(); return START_NOT_STICKY }
        val what = alarms.map { it.id } to timer
        if (what != now) {
            now = what; hush(); main.removeCallbacksAndMessages(null)
            // Stops by itself after ten minutes.
            val since = if (alarms.isNotEmpty()) Alarms.since(this) else Timer.since(this); main.postDelayed({ if (alarms.isNotEmpty()) { missed(this, alarms); Alarms.dismiss(this) } else Timer.quiet(this); look(this) }, (since + Clock.LATE - System.currentTimeMillis()).coerceIn(1000, Clock.LATE))
            light(); play(if (alarms.isNotEmpty()) alarms.firstOrNull { it.tone != "" }?.let { it.tone.orEmpty() } else "")
            if (alarms.any { it.vibrate } || timer) buzz()
        }
        return START_STICKY
    }
    private fun end() { now = null; main.removeCallbacksAndMessages(null); hush(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { hush(); super.onDestroy() }

    @Suppress("DEPRECATION") private fun light() { screen = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "tenshell:alarm").also { it.acquire(Clock.LATE) } }
    private fun hush() {
        player?.let { try { it.stop() } catch (e: IllegalStateException) {}; it.release() }; player = null; beeps?.release(); beeps = null
        getSystemService(VibratorManager::class.java).cancel(); screen?.let { if (it.isHeld) it.release() }; screen = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }; focus = null
    }
    private fun buzz() = getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(500, 500), 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))

    /** Plays [tone], "" for the phone's alarm tone, null for none. Falls back until something sounds. */
    private fun play(tone: String?) {
        if (tone == null) return
        val audio = getSystemService(AudioManager::class.java); val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(how).build().also { audio.requestAudioFocus(it) }
        val quiet = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        val tries = listOfNotNull(tone.takeIf { it.isNotEmpty() }?.let(Uri::parse), Settings.System.DEFAULT_ALARM_ALERT_URI, Uri.parse("content://settings/system/alarm_alert_cache"), File("/product/media/audio/alarms").listFiles()?.minOrNull()?.let(Uri::fromFile))
        for (u in tries) try {
            val p = MediaPlayer(); player = p; p.setAudioAttributes(how); p.setDataSource(this, u); p.isLooping = true; if (quiet) p.setVolume(.125f, .125f)
            p.prepare(); p.start(); return
        } catch (e: Exception) { Log.w("tenshell", "alarm tone $u", e); player?.release(); player = null }
        beeps = ToneGenerator(AudioManager.STREAM_ALARM, 100).also { it.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD) }
    }

    companion object {
        private const val RING = 7401; private const val COUNT = 7402; private const val MISSED = 7403
        private const val LOUD = "alarm"; private const val SOFT = "timer"; private const val LOST = "missed"
        private fun channels(c: Context) {
            val m = c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel(LOUD, "Alarms and Timers", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); setBypassDnd(true) })
            m.createNotificationChannel(NotificationChannel(SOFT, "Running Timer", NotificationManager.IMPORTANCE_LOW))
            m.createNotificationChannel(NotificationChannel(LOST, "Missed Alarms", NotificationManager.IMPORTANCE_LOW))
        }
        private fun button(c: Context, name: String, what: String, code: Int) = Notification.Action.Builder(null, name, Clock.intent(c, what, code)).build()
        private fun page(c: Context, what: String, code: Int) = PendingIntent.getActivity(c, code, Intent(what).setClass(c, ClockActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        private fun builder(c: Context, channel: String) = Notification.Builder(c, channel).setSmallIcon(R.drawable.clock).setColor(Look.ACCENT).setVisibility(Notification.VISIBILITY_PUBLIC)
        private fun ring(c: Context, l: List<Alarm>) = builder(c, LOUD).setCategory(Notification.CATEGORY_ALARM).setContentTitle(l.firstOrNull { it.name.isNotBlank() }?.name ?: "Alarm").setOngoing(true).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(page(c, android.provider.AlarmClock.ACTION_SHOW_ALARMS, 3)).addAction(button(c, "Dismiss", ClockReceiver.DISMISS, 10)).also { if (l.any { a -> a.snooze > 0 }) it.addAction(button(c, "Snooze", ClockReceiver.SNOOZE, 11)) }.also { before(c, it) }.build()
        private fun done(c: Context) = builder(c, LOUD).setCategory(Notification.CATEGORY_ALARM).setContentTitle("Timer").setOngoing(true).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).addExtras(Bundle().apply { putBoolean(TIMES, true) })
            .setContentIntent(page(c, android.provider.AlarmClock.ACTION_SHOW_TIMERS, 4)).addAction(button(c, "Dismiss", ClockReceiver.QUIET, 12)).addAction(button(c, "+1 Minute", ClockReceiver.MORE, 13)).also { before(c, it) }.build()
        /** Marks the notification of a finished timer. */
        const val TIMES = "dev.tenshell.timer"
        /** Before the first unlock the shell can't show its card, so the alarm has a page of its own. */
        private fun before(c: Context, b: Notification.Builder) { if (!c.getSystemService(UserManager::class.java).isUserUnlocked) b.setFullScreenIntent(PendingIntent.getActivity(c, 5, Intent(c, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE), true) }

        /** Starts or stops the ringing to match what is kept. */
        fun look(c: Context) { if (Alarms.ringing(c).isNotEmpty() || Timer.rings(c)) c.startForegroundService(Intent(c, Ringer::class.java)) else if (c.stopService(Intent(c, Ringer::class.java))) c.getSystemService(NotificationManager::class.java).cancel(RING) }
        /** Shows the running timer, or removes it. */
        fun count(c: Context) {
            val m = c.getSystemService(NotificationManager::class.java); if (!Timer.runs(c)) { m.cancel(COUNT); return }
            channels(c); m.notify(COUNT, builder(c, SOFT).setCategory(Notification.CATEGORY_STOPWATCH).setContentTitle("Timer").setOngoing(true).setOnlyAlertOnce(true).setWhen(System.currentTimeMillis() + Timer.left(c)).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setContentIntent(page(c, android.provider.AlarmClock.ACTION_SHOW_TIMERS, 4)).addAction(button(c, "Pause", ClockReceiver.PAUSE, 14)).build())
        }
        fun missed(c: Context, l: List<Alarm>) { if (l.isEmpty()) return; channels(c); for (a in l) c.getSystemService(NotificationManager::class.java).notify("${a.id}", MISSED, builder(c, LOST).setContentTitle("Missed Alarm").setContentText(listOf(Dial.time(c, a.at), a.name).filter { it.isNotBlank() }.joinToString("  ")).setAutoCancel(true).setContentIntent(page(c, android.provider.AlarmClock.ACTION_SHOW_ALARMS, 3)).build()) }
    }
}

/** A ringing alarm before the first unlock. Any key or touch outside Dismiss snoozes it. */
class RingActivity : Activity() {
    private val gone = { if (Alarms.ringing(this).isEmpty() && !Timer.rings(this)) finish() }
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); Look.load(this); setShowWhenLocked(true); setTurnScreenOn(true); window.setDecorFitsSystemWindows(false)
        setContentView(object : View(this) {
            private val name = Look.text(33f, Look.semibold, Color.BLACK, android.graphics.Paint.Align.CENTER); private val word = Look.text(32f, Look.semibold, 0xFF262626.toInt(), android.graphics.Paint.Align.CENTER); private val fill = android.graphics.Paint()
            override fun onDraw(c: Canvas) {
                c.drawColor(Color.WHITE); Dial.draw(c, Dial.DAY, 320f, Dial.half(context)); val t = if (Timer.rings(context)) "Timer" else Alarms.ringing(context).firstOrNull { it.name.isNotBlank() }?.name ?: "Alarm"
                Look.short(t, name, 680f).let { c.drawText(it, 0, it.length, 360f, 84f, name) }
                fill.color = 0xFFF0F0F0.toInt(); c.drawRect(0f, 610f, 720f, 720f, fill); fill.color = 0xFFCCCCCC.toInt(); c.drawRect(359f, 610f, 361f, 720f, fill)
                c.drawText("Dismiss", 180f, 676f, word); c.drawText(if (Timer.rings(context)) "+1 Minute" else "Snooze", 540f, 676f, word)
                postInvalidateDelayed(1000 - System.currentTimeMillis() % 1000)
            }
            override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_UP) over(e.y > 610f && e.x < 360f); return true }
        })
        Clock.hear(gone)
    }
    private fun over(stop: Boolean) = sendBroadcast(Intent(if (Timer.rings(this)) (if (stop) ClockReceiver.QUIET else ClockReceiver.MORE) else if (stop) ClockReceiver.DISMISS else ClockReceiver.SNOOZE).setClass(this, ClockReceiver::class.java))
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean { if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) return super.onKeyDown(code, e); if (e.repeatCount == 0) over(false); return true }
    override fun onDestroy() { Clock.unhear(gone); super.onDestroy() }
}
