package dev.tenshell.clock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.RingtoneManager
import android.os.Bundle
import android.provider.AlarmClock
import android.view.WindowManager.LayoutParams
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Toast
import dev.tenshell.ui.Look
import java.time.DayOfWeek
import java.util.Calendar

/** The Clock app. It is dark in both themes, as in BlackBerry 10. */
class ClockActivity : AppActivity() {
    override fun attachBaseContext(c: Context) {
        super.attachBaseContext(c)
        applyOverrideConfiguration(Configuration().apply { fontScale = 0f; uiMode = Configuration.UI_MODE_NIGHT_YES })
    }
    override fun first() = ClockPage(this)
    override fun asked(i: Intent) {
        val page = pages.first as ClockPage
        when (i.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> { pages.popTo(page); page.look(0); if (Alarms.all(this).isNotEmpty()) pages.push(AlarmsPage(this)) }
            AlarmClock.ACTION_SHOW_TIMERS -> { pages.popTo(page); page.look(3) }
            AlarmClock.ACTION_SET_ALARM -> { pages.popTo(page); page.look(0); pages.push(AlarmPage(this, AskActivity.alarm(i) ?: Alarm(0, AskActivity.soon()))) }
            AlarmClock.ACTION_SET_TIMER -> { pages.popTo(page); page.look(3); pages.push(TimePage(this)) }
        }
    }
}

/** Does what other apps ask of the clock, and opens the Clock app where that is needed. */
class AskActivity : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); val i = intent; val quiet = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        when (i.action) {
            AlarmClock.ACTION_SET_ALARM -> { val a = alarm(i); if (a != null && quiet) { say(Alarms.until(Alarms.save(this, same(a)).next)); return } else open(i) }
            AlarmClock.ACTION_SET_TIMER -> { val s = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0); if (s in 1..86_399) { Timer.put(this, s * 1000L); Timer.start(this); if (!quiet) open(Intent(AlarmClock.ACTION_SHOW_TIMERS)) } else open(Intent(AlarmClock.ACTION_SET_TIMER)) }
            AlarmClock.ACTION_DISMISS_ALARM -> if (Alarms.ringing(this).isNotEmpty()) { Alarms.dismiss(this); Ringer.look(this) } else open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            AlarmClock.ACTION_DISMISS_TIMER -> if (Timer.rings(this)) { Timer.quiet(this); Ringer.look(this) } else open(Intent(AlarmClock.ACTION_SHOW_TIMERS))
            AlarmClock.ACTION_SNOOZE_ALARM -> if (Alarms.ringing(this).isNotEmpty()) { Alarms.snooze(this, i.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 0)); Ringer.look(this) }
        }
        finish()
    }
    /** Shows when the alarm rings, without taking touches from the app below. */
    private fun say(s: String) {
        Look.load(this); window.addFlags(LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE); window.setDecorFitsSystemWindows(false)
        val t = Toast(this); setContentView(t); t.post { t.say(s) }; t.postDelayed({ finish() }, 3200)
    }
    private fun open(i: Intent) = startActivity(Intent(i).setComponent(null).setClass(this, ClockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    /** An equal alarm that exists already is turned on instead of added. */
    private fun same(a: Alarm) = Alarms.all(this).firstOrNull { it.copy(id = 0, on = true, due = 0, later = 0) == a }?.copy(on = true) ?: a

    companion object {
        fun alarm(i: Intent): Alarm? {
            val h = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1); val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0); if (h !in 0..23 || m !in 0..59) return null
            val tone = i.getStringExtra(AlarmClock.EXTRA_RINGTONE)
            return Alarm(0, h * 60 + m, name = i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty(), days = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().filter { it in 1..7 }.map { if (it == Calendar.SUNDAY) DayOfWeek.SUNDAY else DayOfWeek.of(it - 1) }.toSet(),
                vibrate = i.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true), tone = if (tone == AlarmClock.VALUE_RINGTONE_SILENT) "" else tone?.takeIf { it != RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM).toString() })
        }
        /** The time for a new alarm: the next full hour. */
        fun soon() = (Calendar.getInstance()[Calendar.HOUR_OF_DAY] + 1) % 24 * 60
    }
}
