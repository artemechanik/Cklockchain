package org.fossify.clock.activities

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.provider.AlarmClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.fossify.clock.R
import org.fossify.clock.databinding.ActivityAlarmBinding
import org.fossify.clock.extensions.alarmController
import org.fossify.clock.extensions.config
import org.fossify.clock.extensions.dbHelper
import org.fossify.clock.extensions.getFormattedTime
import org.fossify.clock.helpers.ALARM_ID
import org.fossify.clock.helpers.getPassedSeconds
import org.fossify.clock.models.Alarm
import org.fossify.clock.models.AlarmEvent
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.performHapticFeedback
import org.fossify.commons.extensions.showPickSecondsDialog
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.MINUTE_SECONDS
import org.fossify.commons.helpers.isOreoMr1Plus
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import kotlin.math.abs
import kotlin.math.sin

class AlarmActivity : SimpleActivity() {
    companion object {
        private const val DISMISS_SWIPE_DP = 72f
        private const val VERTICAL_DOMINANCE = 1.25f
    }

    private var alarm: Alarm? = null
    private var actionTaken = false
    private var swipeActive = false
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var arrowAnimator: ValueAnimator? = null
    private var activityStarted = false

    private val binding by viewBinding(ActivityAlarmBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        showOverLockscreen()
        updateTextColors(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        val id = intent.getIntExtra(ALARM_ID, -1)
        alarm = dbHelper.getAlarmWithId(id)
        if (alarm == null) {
            finish()
            return
        }

        val label = alarm!!.label.ifEmpty {
            getString(org.fossify.commons.R.string.alarm)
        }

        binding.reminderTitle.text = label
        binding.reminderText.text = getFormattedTime(
            passedSeconds = getPassedSeconds(),
            showSeconds = false,
            makeAmPmSmaller = false
        )

        setupAlarmButtons()
        EventBus.getDefault().register(this)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupAlarmButtons() {
        val background = getProperBackgroundColor()
        val primary = ColorUtils.setAlphaComponent(getProperPrimaryColor(), 255)
        val text = getProperTextColor()

        binding.root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(background, ColorUtils.blendARGB(background, primary, 0.08f))
        )
        binding.reminderText.setTextColor(text)
        binding.reminderTitle.setTextColor(text)
        binding.reminderGuide.setTextColor(text)
        val buttonText = if (ColorUtils.calculateContrast(Color.WHITE, primary) >=
            ColorUtils.calculateContrast(Color.BLACK, primary)
        ) Color.WHITE else Color.BLACK
        binding.reminderSnooze.apply {
            backgroundTintList = null
            setTextColor(buttonText)
            this.background = RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(buttonText, 36)),
                rounded(primary, 24f),
                null
            )
            typeface = binding.reminderTitle.typeface
            this.text = if (config.useSameSnooze) {
                getString(R.string.ring_snooze_for, config.snoozeTime)
            } else {
                getString(R.string.ring_snooze)
            }
            setOnClickListener {
                if (!actionTaken) {
                    actionTaken = true
                    performHapticFeedback()
                    snoozeAlarm()
                }
            }
        }

        val guideColor = ColorUtils.blendARGB(text, primary, 0.3f)
        listOf(binding.reminderArrowTop, binding.reminderArrowMiddle, binding.reminderArrowBottom).forEach {
            it.applyColorFilter(guideColor)
        }

        binding.reminderDismissArea.apply {
            // Accessibility and keyboard activation work; an ordinary touch must complete a swipe.
            setOnClickListener { stopFromGesture() }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        swipeActive = !actionTaken
                        dragDownX = event.rawX
                        dragDownY = event.rawY
                        binding.reminderSwipeContent.animate().cancel()
                    }

                    MotionEvent.ACTION_MOVE -> if (swipeActive) {
                        val distance = (dragDownY - event.rawY).coerceIn(0f, dp(DISMISS_SWIPE_DP))
                        binding.reminderSwipeContent.translationY = -distance * 0.35f
                    }

                    MotionEvent.ACTION_UP -> {
                        val up = dragDownY - event.rawY
                        val sideways = abs(event.rawX - dragDownX)
                        val dismiss = swipeActive && up >= dp(DISMISS_SWIPE_DP) &&
                            up >= sideways * VERTICAL_DOMINANCE
                        swipeActive = false
                        resetSwipeGuide()
                        if (dismiss) stopFromGesture()
                    }

                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                        swipeActive = false
                        resetSwipeGuide()
                    }
                }
                true
            }
        }
        if (activityStarted) startArrowAnimation()
    }

    private fun resetSwipeGuide() {
        binding.reminderSwipeContent.animate().translationY(0f).setDuration(180).start()
    }

    private fun stopFromGesture() {
        if (actionTaken) return
        actionTaken = true
        binding.reminderDismissArea.performHapticFeedback()
        dismissAlarmAndFinish()
    }

    private fun startArrowAnimation() {
        arrowAnimator?.cancel()
        val arrows = listOf(binding.reminderArrowBottom, binding.reminderArrowMiddle, binding.reminderArrowTop)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            arrows.forEachIndexed { index, arrow ->
                arrow.alpha = 0.9f - index * 0.22f
                arrow.translationY = 0f
            }
            return
        }
        arrowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1450L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animation ->
                val value = animation.animatedValue as Float
                arrows.forEachIndexed { index, arrow ->
                    val phase = (value + 1f - index * 0.17f) % 1f
                    val wave = sin(phase * Math.PI).toFloat()
                    arrow.alpha = 0.22f + 0.78f * wave * wave
                    arrow.translationY = -dp(4f) * phase
                }
            }
            start()
        }
    }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onStart() {
        super.onStart()
        activityStarted = alarm != null
        if (activityStarted) startArrowAnimation()
    }

    override fun onStop() {
        activityStarted = false
        arrowAnimator?.cancel()
        arrowAnimator = null
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (alarm != null) {
            swipeActive = false
            resetSwipeGuide()
            setupAlarmButtons()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        when (intent.action) {
            AlarmClock.ACTION_DISMISS_ALARM -> dismissAlarmAndFinish()
            AlarmClock.ACTION_SNOOZE_ALARM -> {
                val durationMinutes = intent.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, -1)
                if (durationMinutes == -1) {
                    snoozeAlarm()
                } else {
                    snoozeAlarm(durationMinutes)
                }
            }

            else -> {
                // no-op. user probably clicked the notification
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        arrowAnimator?.cancel()
        arrowAnimator = null
        EventBus.getDefault().unregister(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            dismissAlarmAndFinish(config.snoozeTime)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun snoozeAlarm(overrideSnoozeDuration: Int? = null) {
        if (overrideSnoozeDuration != null) {
            dismissAlarmAndFinish(overrideSnoozeDuration)
        } else if (config.useSameSnooze) {
            dismissAlarmAndFinish(config.snoozeTime)
        } else {
            alarmController.silenceAlarm(alarm!!.id)
            showPickSecondsDialog(
                curSeconds = config.snoozeTime * MINUTE_SECONDS,
                isSnoozePicker = true,
                cancelCallback = {
                    dismissAlarmAndFinish()
                },
                callback = {
                    config.snoozeTime = it / MINUTE_SECONDS
                    dismissAlarmAndFinish(config.snoozeTime)
                }
            )
        }
    }

    private fun dismissAlarmAndFinish(snoozeMinutes: Int = -1) {
        if (alarm != null) {
            if (snoozeMinutes != -1) {
                alarmController.snoozeAlarm(alarm!!.id, snoozeMinutes)
            } else {
                alarmController.stopAlarm(alarm!!.id)
            }
        }

        finishActivity()
    }

    private fun showOverLockscreen() {
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        if (isOreoMr1Plus()) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onAlarmStoppedEvent(event: AlarmEvent.Stopped) {
        if (event.alarmId == alarm?.id && !isFinishing) {
            finishActivity()
        }
    }

    private fun finishActivity() {
        finish()
        overridePendingTransition(0, 0)
    }
}
