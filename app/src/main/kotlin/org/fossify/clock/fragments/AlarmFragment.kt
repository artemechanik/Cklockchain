package org.fossify.clock.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import org.fossify.clock.activities.MainActivity
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.adapters.AlarmsAdapter
import org.fossify.clock.databinding.FragmentAlarmBinding
import org.fossify.clock.dialogs.AlarmTimeSpinnerDialog
import org.fossify.clock.dialogs.ChangeAlarmSortDialog
import org.fossify.clock.dialogs.EditAlarmDialog
import org.fossify.clock.extensions.alarmController
import org.fossify.clock.extensions.cancelAlarmClock
import org.fossify.clock.extensions.config
import org.fossify.clock.extensions.createNewAlarm
import org.fossify.clock.extensions.dbHelper
import org.fossify.clock.extensions.firstDayOrder
import org.fossify.clock.extensions.handleFullScreenNotificationsPermission
import org.fossify.clock.extensions.updateWidgets
import org.fossify.clock.helpers.DEFAULT_ALARM_MINUTES
import org.fossify.clock.helpers.ShiftChainAuto
import org.fossify.clock.helpers.SORT_BY_ALARM_TIME
import org.fossify.clock.helpers.SORT_BY_DATE_AND_TIME
import org.fossify.clock.helpers.TODAY_BIT
import org.fossify.clock.helpers.TOMORROW_BIT
import org.fossify.clock.helpers.getCurrentDayMinutes
import org.fossify.clock.helpers.getTomorrowBit
import org.fossify.clock.interfaces.ToggleAlarmInterface
import org.fossify.clock.models.Alarm
import org.fossify.clock.models.AlarmEvent
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.updateTextColors
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import androidx.core.graphics.ColorUtils
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.SORT_BY_CUSTOM
import org.fossify.commons.helpers.SORT_BY_DATE_CREATED
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.AlarmSound
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class AlarmFragment : Fragment(), ToggleAlarmInterface {
    private var alarms = ArrayList<Alarm>()
    private var currentEditAlarmDialog: EditAlarmDialog? = null

    private lateinit var binding: FragmentAlarmBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAlarmBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EventBus.getDefault().register(this)
    }

    override fun onDestroy() {
        EventBus.getDefault().unregister(this)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        ShiftChainAuto.catchUpIfMissed(requireContext())
        setupViews()
    }

    fun showSortingDialog() {
        ChangeAlarmSortDialog(activity as SimpleActivity) {
            setupAlarms()
        }
    }

    private fun setupViews() {
        binding.apply {
            applyAlarmTheme()
            listOf(shiftChain1, shiftChain2, shiftChain3).forEachIndexed { index, button ->
                val shift = index + 1
                button.setOnClickListener {
enableShiftChain(shift)
                }
                button.setOnLongClickListener {
                    pickShiftChainStart(shift)
                    true
                }
            }
            updateShiftChainButtonTexts()
            setupShiftChainAuto()
            alarmFab.setOnClickListener {
                val newAlarm = root.context.createNewAlarm(DEFAULT_ALARM_MINUTES, 0)
                newAlarm.isEnabled = true
                newAlarm.days = getTomorrowBit()
                openEditAlarm(newAlarm)
            }
        }

        setupAlarms()
    }



    private fun applyAlarmTheme() {
        val context = requireContext()
        val background = context.getProperBackgroundColor()
        val text = context.getProperTextColor()
        val primary = context.getProperPrimaryColor()
        val dp = context.resources.displayMetrics.density
        val neutral = ColorUtils.blendARGB(background, text, 0.07f)
        val border = ColorUtils.blendARGB(background, text, 0.30f)

        context.updateTextColors(binding.alarmFragment)
        binding.alarmFragment.setBackgroundColor(background)
        binding.chainHeroContent.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(ColorUtils.setAlphaComponent(background, 238),
                ColorUtils.setAlphaComponent(background, 190),
                ColorUtils.setAlphaComponent(background, 25))
        )
        binding.nextAlarmHeader.setTextColor(text)
        binding.chainNextTime.setTextColor(text)
        binding.shiftChainTomorrow.setTextColor(text)
        binding.shiftChainSkip.setTextColor(primary)
        val appTypeface = binding.nextAlarmHeader.typeface
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        binding.shiftChainAutoToggle.apply {
            setTextColor(text)
            this.typeface = appTypeface
            trackTintList = ColorStateList(states, intArrayOf(primary, border))
            thumbTintList = ColorStateList(states, intArrayOf(
                if (ColorUtils.calculateLuminance(primary) > 0.4) Color.BLACK else Color.WHITE, text
            ))
        }

        fun card(fill: Int, stroke: Int, width: Int) = GradientDrawable().apply {
            cornerRadius = 14 * dp
            setColor(fill)
            setStroke((width * dp).toInt().coerceAtLeast(1), stroke)
        }

        listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3).forEach { button ->
            button.typeface = appTypeface
            button.setTextColor(text)
            button.backgroundTintList = null
            button.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed),
                    card(ColorUtils.blendARGB(background, primary, 0.25f), primary, 2))
                addState(intArrayOf(android.R.attr.state_selected),
                    card(ColorUtils.blendARGB(background, primary, 0.14f), primary, 2))
                addState(intArrayOf(), card(neutral, border, 1))
            }
            button.compoundDrawables[1]?.mutate()?.setTint(if (button.isSelected) primary else text)
        }

        binding.alarmFab.backgroundTintList = ColorStateList.valueOf(primary)
        binding.alarmFab.setColorFilter(if (ColorUtils.calculateLuminance(primary) > 0.4) Color.BLACK else Color.WHITE)
    }

    private fun setupShiftChainAuto() {
        val context = requireContext()
        val tomorrowShift = ShiftChainAuto.shiftFor(context, ShiftChainAuto.tomorrow())
        binding.shiftChainTomorrow.text = if (tomorrowShift == null) {
            getString(org.fossify.clock.R.string.shift_chain_tomorrow_off)
        } else {
            getString(org.fossify.clock.R.string.shift_chain_tomorrow_shift, tomorrowShift)
        }
        binding.shiftChainSkip.visibility =
            if (tomorrowShift == null) android.view.View.GONE else android.view.View.VISIBLE
        binding.shiftChainAutoToggle.setOnCheckedChangeListener(null)
        binding.shiftChainAutoToggle.isChecked = context.config.shiftChainAutoEnabled
        binding.shiftChainAutoToggle.setOnCheckedChangeListener { _, isChecked ->
            context.config.shiftChainAutoEnabled = isChecked
            if (isChecked) {
                ShiftChainAuto.scheduleDailyCheck(context)
                if (java.time.LocalTime.now().hour >= 21) {
                    ShiftChainAuto.applyForTomorrow(context)
                    setupAlarms()
                }
            }
        }
        binding.shiftChainSkip.setOnClickListener {
            context.config.shiftChainSkipDate = ShiftChainAuto.tomorrow().toString()
            ShiftChainAuto.setChain(context, null)
            setupAlarms()
            activity?.toast(org.fossify.clock.R.string.shift_chain_skipped)
        }
    }

    // Chain shape: six alarms at +0/+5/+10/+20/+30/+40 minutes from the first one.
    private val shiftChainOffsets = listOf(0, 5, 10, 20, 30, 40)

    private fun shiftChainStart(shift: Int): Int =
        requireContext().config.shiftChainStartMinutes[shift - 1]

    private fun shiftChainTimes(shift: Int): List<Int> =
        shiftChainOffsets.map { (shiftChainStart(shift) + it) % (24 * 60) }

    private fun formatMinutes(minutes: Int): String =
        String.format("%02d:%02d", minutes / 60, minutes % 60)

    private fun updateShiftChainButtonTexts() {
        val nextPair = alarms.filter { it.isEnabled }
            .mapNotNull { alarm -> org.fossify.clock.helpers.getTimeOfNextAlarm(alarm)?.let { alarm to it } }
            .minByOrNull { it.second.timeInMillis }
        binding.nextAlarmHeader.text = if (nextPair == null) {
            "Наступного будильника немає"
        } else {
            val diff = ((nextPair.second.timeInMillis - System.currentTimeMillis()) / 60000).toInt().coerceAtLeast(0)
            "Наступний через ${diff / 60} год ${diff % 60} хв"
        }
        binding.chainNextTime.text = nextPair?.let { formatMinutes(it.first.timeInMinutes) }.orEmpty()
        binding.chainNextTime.visibility = if (nextPair == null) android.view.View.GONE else android.view.View.VISIBLE
        listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3).forEachIndexed { index, button ->
            button.text = "${index + 1} зміна\n${formatMinutes(shiftChainStart(index + 1))}"
        }
    }

    // Long-press a shift button to choose the first alarm time; the rest follow.
    private fun pickShiftChainStart(shift: Int) {
        val start = shiftChainStart(shift)
        val oldTimes = shiftChainTimes(shift).toSet()
        val chain = requireContext().dbHelper.getAlarms().filter {
            it.label == "Clockchain · ланцюг" || it.label == "Cklockchain · ланцюг" ||
                it.label.matches(Regex("Cklockchain · [123] зміна"))
        }
        val wasActive = chain.size >= 6 && chain.all { it.isEnabled } &&
            chain.map { it.timeInMinutes }.toSet() == oldTimes
        val safeActivity = activity as? SimpleActivity ?: return
        AlarmTimeSpinnerDialog(
            activity = safeActivity,
            initialMinutes = start,
            use24HourFormat = true,
            showNextOccurrence = false,
        ) { hourOfDay, minute ->
            val starts = requireContext().config.shiftChainStartMinutes.toMutableList()
            starts[shift - 1] = hourOfDay * 60 + minute
            requireContext().config.shiftChainStartMinutes = starts
            updateShiftChainButtonTexts()
            if (wasActive) {
                // Move the live chain to the new times right away.
                enableShiftChain(shift, forceEnable = true)
            } else {
                setupAlarms()
            }
            activity?.toast(
                getString(
                    org.fossify.clock.R.string.shift_chain_start_saved,
                    shift,
                    formatMinutes(starts[shift - 1])
                )
            )
        }
    }

    private fun enableShiftChain(shift: Int, forceEnable: Boolean = false) {
        val safeActivity = activity as? SimpleActivity ?: return
        safeActivity.handleFullScreenNotificationsPermission { granted ->
            if (!granted) {
                return@handleFullScreenNotificationsPermission
            }

            val context = requireContext()
            val label = "Clockchain · ланцюг"
            val times = shiftChainTimes(shift)
            val targetDate = if (times.first() > getCurrentDayMinutes()) java.time.LocalDate.now() else java.time.LocalDate.now().plusDays(1)
            val dayBit = 1 shl (targetDate.dayOfWeek.value - 1)
            // Manual decision blocks auto only for its own target date.
            context.config.shiftChainManualDate = targetDate.toString()

            // One chain of six alarms total: the shift buttons only move its hour.
            // Old per-shift labels are adopted so earlier chains merge into this one.
            val chainAlarms = context.dbHelper.getAlarms().filter {
                it.label == label || it.label == "Cklockchain · ланцюг" || it.label.matches(Regex("Cklockchain · [123] зміна"))
            }
            // Position in the chain is by time order, so melodies stay with their slot.
            val chosen = chainAlarms
                .sortedWith(compareByDescending<org.fossify.clock.models.Alarm> { it.isEnabled }
                    .thenBy { it.timeInMinutes })
                .take(shiftChainOffsets.size)
                .sortedBy { it.timeInMinutes }
            val extras = chainAlarms.filter { alarm -> chosen.none { it.id == alarm.id } }
            if (extras.isNotEmpty()) {
                context.dbHelper.deleteAlarms(ArrayList(extras))
            }

            val isActive = chosen.size == times.size &&
                chosen.all { it.isEnabled } &&
                chosen.map { it.timeInMinutes }.toSet() == times.toSet()

            if (isActive && !forceEnable) {
                chosen.forEach { alarm ->
                    alarm.isEnabled = false
                    alarm.label = label
                    context.dbHelper.updateAlarm(alarm)
                    safeActivity.cancelAlarmClock(alarm)
                }
                context.updateWidgets()
                (safeActivity as? MainActivity)?.updateClockTabAlarm()
                setupAlarms()
                safeActivity.toast(
                    getString(org.fossify.clock.R.string.shift_chain_disabled, shift)
                )
                return@handleFullScreenNotificationsPermission
            }

            var saved = 0
            times.forEachIndexed { index, timeInMinutes ->
                val alarm = chosen.getOrNull(index)
                    ?: context.createNewAlarm(timeInMinutes, dayBit)

                alarm.timeInMinutes = timeInMinutes
                alarm.days = dayBit
                alarm.isEnabled = true
                alarm.oneShot = false
                alarm.label = label

                val ok = if (alarm.id == 0) {
                    alarm.id = context.dbHelper.insertAlarm(alarm)
                    alarm.id != -1
                } else {
                    context.dbHelper.updateAlarm(alarm)
                }

                if (ok) {
                    saved++
                    (safeActivity as? MainActivity)?.alarmController?.scheduleNextOccurrence(
                        alarm = alarm,
                        showToasts = false
                    )
                }
            }

            context.updateWidgets()
            (safeActivity as? MainActivity)?.updateClockTabAlarm()
            setupAlarms()
            if (saved == times.size) {
                safeActivity.toast(
                    getString(
                        org.fossify.clock.R.string.shift_chain_enabled,
                        shift,
                        formatMinutes(times.first()),
                        formatMinutes(times.last())
                    )
                )
            } else {
                safeActivity.toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun updateShiftChainButtons(alarms: ArrayList<org.fossify.clock.models.Alarm>) {
        updateShiftChainButtonTexts()
        val chain = alarms.filter {
            it.label == "Clockchain · ланцюг" || it.label == "Cklockchain · ланцюг" ||
                it.label.matches(Regex("Cklockchain · [123] зміна"))
        }
        val activeShift = if (chain.size >= 6 && chain.all { it.isEnabled }) {
            val chainTimes = chain.map { it.timeInMinutes }.toSet()
            (1..3).firstOrNull { shiftChainTimes(it).toSet() == chainTimes }
        } else {
            null
        }
        binding.chainLandscape.setImageResource(
            when (activeShift) {
                2 -> org.fossify.clock.R.drawable.chain_day
                3 -> org.fossify.clock.R.drawable.chain_night
                else -> org.fossify.clock.R.drawable.chain_dawn
            }
        )
        listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3).forEachIndexed { index, button ->
            button.isSelected = index + 1 == activeShift
            button.compoundDrawables[1]?.mutate()?.setTint(
                if (button.isSelected) requireContext().getProperPrimaryColor() else requireContext().getProperTextColor()
            )
        }
    }

    private fun getSortedAlarms(callback: (alarms: ArrayList<Alarm>) -> Unit) {
        val safeContext = context ?: return
        ensureBackgroundThread {
            var newAlarms = context?.dbHelper?.getAlarms()
            if (newAlarms == null) {
                activity?.runOnUiThread {
                    callback(arrayListOf())
                }
                return@ensureBackgroundThread
            }

            when (safeContext.config.alarmSort) {
                SORT_BY_ALARM_TIME -> newAlarms.sortBy { it.timeInMinutes }
                SORT_BY_DATE_CREATED -> newAlarms.sortBy { it.id }
                SORT_BY_DATE_AND_TIME -> newAlarms.sortWith(compareBy<Alarm> {
                    safeContext.firstDayOrder(it.days)
                }.thenBy {
                    it.timeInMinutes
                })

                SORT_BY_CUSTOM -> {
                    val customAlarmsSortOrderString = activity?.config?.alarmsCustomSorting
                    if (customAlarmsSortOrderString == "") {
                        newAlarms.sortBy { it.id }
                    } else {
                        val customAlarmsSortOrder: List<Int> =
                            customAlarmsSortOrderString?.split(", ")?.map { it.toInt() }!!
                        val alarmsIdValueMap = newAlarms.associateBy { it.id }

                        val sortedAlarms: ArrayList<Alarm> = ArrayList()
                        customAlarmsSortOrder.map { id ->
                            if (alarmsIdValueMap[id] != null) {
                                sortedAlarms.add(alarmsIdValueMap[id] as Alarm)
                            }
                        }

                        newAlarms =
                            (sortedAlarms + newAlarms.filter { it !in sortedAlarms }) as ArrayList<Alarm>
                    }
                }
            }

            activity?.runOnUiThread {
                callback(newAlarms)
            }
        }
    }

    private fun setupAlarms() {
        getSortedAlarms { sortedAlarms ->
            alarms = sortedAlarms
            updateShiftChainButtons(alarms)
            val safeActivity = activity as? SimpleActivity ?: return@getSortedAlarms
            var currAdapter = binding.alarmsList.adapter as? AlarmsAdapter
            if (currAdapter == null) {
                currAdapter = AlarmsAdapter(
                    activity = safeActivity,
                    alarms = alarms,
                    toggleAlarmInterface = this,
                    recyclerView = binding.alarmsList
                ) {
                    openEditAlarm(it as Alarm)
                }.apply {
                    binding.alarmsList.adapter = this
                }
            } else {
                currAdapter.apply {
                    updatePrimaryColor()
                    updateBackgroundColor(safeActivity.getProperBackgroundColor())
                    updateTextColor(safeActivity.getProperTextColor())
                    updateItems(alarms)
                }
            }
            binding.alarmsPlaceholder.beVisibleIf(alarms.isEmpty())
        }
    }

    private fun openEditAlarm(alarm: Alarm) {
        currentEditAlarmDialog = EditAlarmDialog(activity as SimpleActivity, alarm) {
            alarm.id = it
            currentEditAlarmDialog = null
            setupAlarms()
            checkAlarmState(alarm)
        }
    }

    override fun alarmToggled(id: Int, isEnabled: Boolean) {
        (activity as SimpleActivity).handleFullScreenNotificationsPermission { granted ->
            if (granted) {
                if (requireContext().dbHelper.updateAlarmEnabledState(id, isEnabled)) {
                    val alarm = alarms.firstOrNull { it.id == id }
                        ?: return@handleFullScreenNotificationsPermission
                    alarm.isEnabled = isEnabled
                    checkAlarmState(alarm)
                    if (!alarm.isEnabled && alarm.oneShot) {
                        requireContext().dbHelper.deleteAlarms(arrayListOf(alarm))
                        setupAlarms()
                    }
                } else {
                    requireActivity().toast(org.fossify.commons.R.string.unknown_error_occurred)
                }
                requireContext().updateWidgets()
            } else {
                setupAlarms()
            }
        }
    }

    private fun checkAlarmState(alarm: Alarm) {
        val activity = activity as? MainActivity ?: return
        if (alarm.isEnabled) {
            activity.alarmController.scheduleNextOccurrence(alarm = alarm, showToasts = true)
        } else {
            activity.cancelAlarmClock(alarm)
        }
        activity.updateClockTabAlarm()
    }

    fun updateAlarmSound(alarmSound: AlarmSound) {
        currentEditAlarmDialog?.updateSelectedAlarmSound(alarmSound)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(@Suppress("unused") event: AlarmEvent.Refresh) {
        setupAlarms()
    }
}
