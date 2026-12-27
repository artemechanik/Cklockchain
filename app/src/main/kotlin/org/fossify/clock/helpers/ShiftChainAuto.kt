package org.fossify.clock.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.fossify.clock.extensions.alarmController
import org.fossify.clock.extensions.cancelAlarmClock
import org.fossify.clock.extensions.config
import org.fossify.clock.extensions.createNewAlarm
import org.fossify.clock.extensions.dbHelper
import org.fossify.clock.receivers.ShiftChainReceiver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Clockchain schedule automation.
 *
 * The brigade B schedule for 2027 (with the vacation plan already applied)
 * lives in assets/grafik-b-2027.csv. Once a day at 21:00 the app looks at
 * tomorrow: a shift means the chain is set for that shift, a day off means
 * the chain is disabled. A manual button press wins for that evening.
 */
object ShiftChainAuto {
    private val offsets = listOf(0, 5, 10, 20, 30, 40)
    private const val LABEL = "Clockchain · ланцюг"
    private const val REQUEST_CODE = 7701

    /** Shift number for a date, or null for a day off / unknown date. */
    fun shiftFor(context: Context, date: LocalDate): Int? {
        return try {
            context.assets.open("grafik-b-2027.csv").bufferedReader().useLines { lines ->
                lines.drop(1).firstOrNull { it.startsWith(date.toString()) }
                    ?.split(",")?.getOrNull(1)?.toIntOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun tomorrow(): LocalDate = LocalDate.now().plusDays(1)

    /** Schedule the next daily 21:00 check. Safe to call repeatedly. */
    fun scheduleDailyCheck(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ShiftChainReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        var next = LocalDateTime.of(LocalDate.now(), LocalTime.of(21, 0))
        if (!next.isAfter(LocalDateTime.now())) {
            next = next.plusDays(1)
        }
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                pendingIntent
            )
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                pendingIntent
            )
        }
    }

    /**
     * Quiet catch-up: if the 21:00 check was missed today (phone off),
     * run it now. Called on app open and after boot.
     */
    fun catchUpIfMissed(context: Context) {
        scheduleDailyCheck(context)
        val config = context.config
        if (!config.shiftChainAutoEnabled) return
        val today = LocalDate.now().toString()
        if (LocalTime.now().hour >= 21 && config.shiftChainLastAutoCheck != today) {
            applyForTomorrow(context)
        }
    }

    /** The evening decision. Returns a short human-readable result. */
    fun applyForTomorrow(context: Context): String {
        val config = context.config
        config.shiftChainLastAutoCheck = LocalDate.now().toString()
        if (!config.shiftChainAutoEnabled) return "auto off"

        val date = tomorrow()
        if (config.shiftChainManualDate == date.toString()) {
            return "manual override for $date"
        }
        if (config.shiftChainSkipDate == date.toString()) {
            setChain(context, null)
            return "skipped $date"
        }

        val shift = shiftFor(context, date)
        setChain(context, shift)
        return if (shift == null) "day off $date" else "shift $shift on $date"
    }

    /** Enable the chain for a shift tomorrow, or disable it when shift is null. */
    fun setChain(context: Context, shift: Int?) {
        val chain = context.dbHelper.getAlarms().filter {
            it.label == LABEL || it.label == "Clockchain · ланцюг" || it.label == "Cklockchain · ланцюг" || it.label.matches(Regex("Cklockchain · [123] зміна"))
        }
        val chosen = chain
            .sortedWith(
                compareByDescending<org.fossify.clock.models.Alarm> { it.isEnabled }
                    .thenBy { it.timeInMinutes }
            )
            .take(offsets.size)
            .sortedBy { it.timeInMinutes }
        val extras = chain.filter { alarm -> chosen.none { it.id == alarm.id } }
        if (extras.isNotEmpty()) {
            context.dbHelper.deleteAlarms(ArrayList(extras))
        }

        if (shift == null) {
            chosen.forEach { alarm ->
                alarm.isEnabled = false
                alarm.label = LABEL
                context.dbHelper.updateAlarm(alarm)
                context.cancelAlarmClock(alarm)
            }
            return
        }

        val start = context.config.shiftChainStartMinutes[shift - 1]
        val times = offsets.map { (start + it) % (24 * 60) }
        times.forEachIndexed { index, timeInMinutes ->
            val alarm = chosen.getOrNull(index)
                ?: context.createNewAlarm(timeInMinutes, TOMORROW_BIT)
            alarm.timeInMinutes = timeInMinutes
            alarm.days = 1 shl (tomorrow().dayOfWeek.value - 1)
            alarm.isEnabled = true
            alarm.oneShot = false
            alarm.label = LABEL
            val ok = if (alarm.id == 0) {
                alarm.id = context.dbHelper.insertAlarm(alarm)
                alarm.id != -1
            } else {
                context.dbHelper.updateAlarm(alarm)
            }
            if (ok) {
                context.alarmController.scheduleNextOccurrence(alarm, showToasts = false)
            }
        }
    }
}
