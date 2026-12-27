package org.fossify.clock.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
        if (intent.action == ACTION_TICK || intent.action == Intent.ACTION_USER_PRESENT) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ClockchainWidget::class.java))
            ids.forEach { updateWidget(context, manager, it) }
            scheduleNextMinute(context)
        }
    }

    private fun scheduleNextMinute(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        if (manager.getAppWidgetIds(ComponentName(context, ClockchainWidget::class.java)).isEmpty()) return
        val next = System.currentTimeMillis() / 60000 * 60000 + 60000 + 200
        val intent = Intent(context, ClockchainWidget::class.java).setAction(ACTION_TICK)
        val pending = PendingIntent.getBroadcast(context, 7702, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC, next, pending)
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, next, pending)
        }
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, id: Int) {
        val now = LocalDateTime.now()
        val locale = Locale("uk")
        val weekday = now.format(DateTimeFormatter.ofPattern("EEEE", locale))
        val time = now.format(DateTimeFormatter.ofPattern("HH:mm"))
        val spannable = SpannableString(time)
        for (i in 0..1) {
            if (time[i] == '1') {
                spannable.setSpan(ForegroundColorSpan(Color.parseColor("#E60012")), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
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
