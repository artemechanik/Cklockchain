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
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.graphics.ColorUtils
import org.fossify.clock.R
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.databinding.DialogMyTimePickerBinding
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import java.util.Locale

class MyTimePickerDialogDialog(val activity: SimpleActivity, val initialSeconds: Int, val callback: (result: Int) -> Unit) {
    private val binding = DialogMyTimePickerBinding.inflate(activity.layoutInflater)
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
        val secondary = ColorUtils.blendARGB(background, text, 0.63f)
        binding.apply {
            val labels = listOf(myTimePickerHoursLabel, myTimePickerMinutesLabel, myTimePickerSecondsLabel)
            labels.forEach { it.setTextColor(secondary) }
            val baseTypeface = myTimePickerHoursLabel.typeface
            val selectedTypeface = Typeface.create(baseTypeface, Typeface.BOLD)
            listOf(myTimePickerColonOne, myTimePickerColonTwo).forEach {
                it.setTextColor(text)
                it.typeface = selectedTypeface
            }
            myTimePickerSurface.background = rounded(ColorUtils.blendARGB(background, text, 0.035f), 22f)
            myTimePickerSelection.background = rounded(ColorUtils.blendARGB(background, primary, 0.16f), 16f)
            val wheels = listOf(myTimePickerHours, myTimePickerMinutes, myTimePickerSeconds)
            wheels.forEach { wheel ->
                wheel.setTypeface(baseTypeface)
                wheel.setSelectedTypeface(selectedTypeface)
                wheel.textColor = ColorUtils.blendARGB(background, text, 0.48f)
                wheel.selectedTextColor = text
                wheel.dividerColor = Color.TRANSPARENT
                wheel.setWrapSelectorWheel(true)
            }
            myTimePickerHours.setMaxFlingVelocityCoefficient(5)
            myTimePickerMinutes.setMaxFlingVelocityCoefficient(3)
            myTimePickerSeconds.setMaxFlingVelocityCoefficient(3)
            val duration = initialSeconds.coerceIn(0, 86399)
            myTimePickerHours.value = duration / 3600
            myTimePickerMinutes.value = duration / 60 % 60
            myTimePickerSeconds.value = duration % 60
            fun describe() {
                wheels.forEachIndexed { index, wheel ->
                    wheel.contentDescription = "${labels[index].text} ${String.format(Locale.getDefault(), "%02d", wheel.value)}"
                }
            }
            describe()
            wheels.forEach { wheel ->
                wheel.setOnValueChangedListener { picker, _, _ ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastHapticAt >= 45L) {
                        hapticTick(picker)
                        lastHapticAt = now
                    }
                    describe()
                }
            }
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                callback(binding.myTimePickerHours.value * 3600 + binding.myTimePickerMinutes.value * 60 + binding.myTimePickerSeconds.value)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.clock_timer_duration_title)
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

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * activity.resources.displayMetrics.density
    }
}
