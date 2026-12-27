package org.fossify.clock.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import org.fossify.clock.R
import org.fossify.clock.activities.MainActivity
import org.fossify.clock.extensions.dbHelper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class ClockchainWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateWidget(context, manager, it) }
        scheduleNextMinute(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in setOf(
                ACTION_TICK,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED
            )
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ClockchainWidget::class.java))
            ids.forEach { updateWidget(context, manager, it) }
            scheduleNextMinute(context)
        }
    }

    private fun scheduleNextMinute(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        if (manager.getAppWidgetIds(ComponentName(context, ClockchainWidget::class.java)).isEmpty()) return
        // Use the monotonic clock so a backward wall-clock adjustment cannot strand the tick.
        val elapsed = SystemClock.elapsedRealtime()
        val delay = 60_000L - Math.floorMod(System.currentTimeMillis(), 60_000L)
        val next = elapsed + delay
        val intent = Intent(context, ClockchainWidget::class.java).setAction(ACTION_TICK)
        val pending = PendingIntent.getBroadcast(context, 7702, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, next, pending)
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, next, pending)
        }
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, id: Int) {
        val now = LocalDateTime.now()
        val locale = Locale("uk")
        val weekday = now.format(DateTimeFormatter.ofPattern("EEEE", locale))
        val date = now.format(DateTimeFormatter.ofPattern("d MMM", locale))
        val nextAlarm = try {
            context.dbHelper.getAlarms().filter { it.isEnabled }.minByOrNull { it.timeInMinutes }
        } catch (_: Exception) { null }
        val tomorrowShift = ShiftChainAuto.shiftFor(context, LocalDate.now().plusDays(1))
        val tomorrowText = if (tomorrowShift != null) "завтра $tomorrowShift зміна" else "завтра вихідний"
        val options = manager.getAppWidgetOptions(id)
        val layoutId = if (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) >= 320) R.layout.widget_clockchain_wide else R.layout.widget_clockchain
        val views = RemoteViews(context.packageName, layoutId)
        views.setTextViewText(R.id.widget_weekday, weekday)
        // The launcher owns the digits. Delayed updates can only affect the accent.
        val accent = Color.rgb(230, 0, 18)
        views.setTextColor(R.id.widget_hour_tens, if (now.hour / 10 == 1) accent else Color.WHITE)
        views.setTextColor(R.id.widget_hour_units, if (now.hour % 10 == 1) accent else Color.WHITE)
        if (nextAlarm != null) {
            val alarmTime = "%02d:%02d".format(nextAlarm.timeInMinutes / 60, nextAlarm.timeInMinutes % 60)
            views.setTextViewText(R.id.widget_line_left, "$date ·")
            views.setViewVisibility(R.id.widget_alarm_icon, View.VISIBLE)
            views.setTextViewText(R.id.widget_line_right, "$alarmTime · $tomorrowText")
        } else {
            views.setTextViewText(R.id.widget_line_left, "$date · $tomorrowText")
            views.setViewVisibility(R.id.widget_alarm_icon, View.GONE)
            views.setTextViewText(R.id.widget_line_right, "")
        }
        val openIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, 7703, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_clockchain_root, pending)
        manager.updateAppWidget(id, views)
    }

    companion object {
        const val ACTION_TICK = "org.fossify.cklockchain.WIDGET_TICK"
    }
}
