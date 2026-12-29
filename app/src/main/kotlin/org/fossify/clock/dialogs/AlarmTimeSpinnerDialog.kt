package org.fossify.clock.dialogs

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.graphics.ColorUtils
import org.fossify.clock.R
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.databinding.DialogAlarmTimeSpinnerBinding
import org.fossify.clock.helpers.getCurrentDayMinutes
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import java.text.DateFormatSymbols
import java.util.Locale

/** Shared two-wheel picker for alarms and the start time of a shift chain. */
class AlarmTimeSpinnerDialog(
    private val activity: SimpleActivity,
    initialMinutes: Int,
    use24HourFormat: Boolean,
    private val showNextOccurrence: Boolean,
    private val callback: (hourOfDay: Int, minute: Int) -> Unit,
) {
    private val binding = DialogAlarmTimeSpinnerBinding.inflate(activity.layoutInflater)
    private var lastHapticAt = 0L
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        activity.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        activity.getSystemService(Vibrator::class.java)
    }

    init {
        val background = activity.getProperBackgroundColor()
        val text = activity.getProperTextColor()
        val primary = activity.getProperPrimaryColor()
        val secondaryText = ColorUtils.blendARGB(background, text, 0.63f)
        val wheelText = ColorUtils.blendARGB(background, text, 0.48f)

        binding.apply {
            alarmSpinnerHoursLabel.setTextColor(secondaryText)
            alarmSpinnerMinutesLabel.setTextColor(secondaryText)
            alarmSpinnerSummary.setTextColor(secondaryText)
            alarmSpinnerColon.setTextColor(text)
            alarmSpinnerSurface.background = rounded(ColorUtils.blendARGB(background, text, 0.035f), 22f)
            alarmSpinnerSelection.background = rounded(ColorUtils.blendARGB(background, primary, 0.16f), 16f)

            val baseTypeface = alarmSpinnerHoursLabel.typeface
            val selectedTypeface = Typeface.create(baseTypeface, Typeface.BOLD)
            alarmSpinnerColon.typeface = selectedTypeface
            listOf(alarmSpinnerHours, alarmSpinnerMinutes).forEach { wheel ->
                wheel.setTypeface(baseTypeface)
                wheel.setSelectedTypeface(selectedTypeface)
                wheel.textColor = wheelText
                wheel.selectedTextColor = text
                wheel.dividerColor = Color.TRANSPARENT
                wheel.setWrapSelectorWheel(true)
            }

            // Smaller divisors allow a higher fling velocity. Keep hours precise
            // while letting a fast swipe travel farther on the 60-minute wheel.
            alarmSpinnerHours.setMaxFlingVelocityCoefficient(5)
            alarmSpinnerMinutes.setMaxFlingVelocityCoefficient(3)

            // Keep the 24-hour value internally in both display formats.
            // In 12-hour mode AM/PM is part of the hour wheel, so a third wheel isn't needed.
            if (!use24HourFormat) {
                val locale = Locale.getDefault()
                val periods = DateFormatSymbols.getInstance(locale).amPmStrings
                alarmSpinnerHours.displayedValues = Array(24) { hour ->
                    String.format(locale, "%02d %s", (hour + 11) % 12 + 1, periods[hour / 12])
                }
                alarmSpinnerHours.setSelectedTextSize(sp(28f))
                alarmSpinnerHours.setTextSize(sp(20f))
            }

            val normalized = Math.floorMod(initialMinutes, 24 * 60)
            alarmSpinnerHours.value = normalized / 60
            alarmSpinnerMinutes.value = normalized % 60

            listOf(alarmSpinnerHours, alarmSpinnerMinutes).forEach { wheel ->
                wheel.setOnValueChangedListener { picker, _, _ ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastHapticAt >= 45L) {
                        hapticTick(picker)
                        lastHapticAt = now
                    }
                    updateSelection()
                }
            }

            alarmSpinnerSummary.visibility = if (showNextOccurrence) View.VISIBLE else View.GONE
            updateSelection()
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                callback(binding.alarmSpinnerHours.value, binding.alarmSpinnerMinutes.value)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.alarm_spinner_title)
            }
    }

    private fun hapticTick(view: View) {
        val motor = vibrator
        if (motor == null || !motor.hasVibrator()) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }

        // A short explicit pulse avoids relying on the OEM's CLOCK_TICK mapping.
        // Mark it as touch feedback so Android can apply the user's haptic settings.
        val amplitude = if (motor.hasAmplitudeControl()) 160 else VibrationEffect.DEFAULT_AMPLITUDE
        val tick = VibrationEffect.createOneShot(16L, amplitude)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attributes = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
            motor.vibrate(tick, attributes)
        } else {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            motor.vibrate(tick, attributes)
        }
    }

    private fun updateSelection() = with(binding) {
        val hour = alarmSpinnerHours.value
        val minute = alarmSpinnerMinutes.value
        val hourLabel = alarmSpinnerHours.displayedValues?.getOrNull(hour)
            ?: String.format(Locale.getDefault(), "%02d", hour)
        alarmSpinnerHours.contentDescription =
            activity.getString(R.string.alarm_spinner_hours) + " " + hourLabel
        alarmSpinnerMinutes.contentDescription =
            activity.getString(R.string.alarm_spinner_minutes) + " " +
                String.format(Locale.getDefault(), "%02d", minute)

        if (showNextOccurrence) {
            val current = getCurrentDayMinutes()
            val selected = hour * 60 + minute
            val elapsed = Math.floorMod(selected - current, 24 * 60).let { if (it == 0) 24 * 60 else it }
            val day = activity.getString(
                if (selected > current) org.fossify.commons.R.string.today
                else org.fossify.commons.R.string.tomorrow
            )
            alarmSpinnerSummary.text = activity.getString(
                R.string.alarm_spinner_next, day, elapsed / 60, elapsed % 60
            )
        }
    }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * activity.resources.displayMetrics.density
    }

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, activity.resources.displayMetrics)
}
