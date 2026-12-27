package org.fossify.clock.fragments

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import org.fossify.clock.activities.MainActivity
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.adapters.AlarmsAdapter
import org.fossify.clock.databinding.FragmentAlarmBinding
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
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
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
            requireContext().updateTextColors(alarmFragment)
            listOf(shiftChain1, shiftChain2, shiftChain3).forEachIndexed { index, button ->
                val shift = index + 1
                button.setOnClickListener {
                    // Manual decision for tomorrow wins over the evening auto check.
                    requireContext().config.shiftChainManualDate =
                        ShiftChainAuto.tomorrow().toString()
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
        val now = java.util.Calendar.getInstance()
        val nowMinutes = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        val enabled = alarms.filter { it.isEnabled }
        val next = enabled.filter { it.timeInMinutes > nowMinutes }.minByOrNull { it.timeInMinutes }
            ?: enabled.minByOrNull { it.timeInMinutes }
        binding.nextAlarmHeader.text = if (next == null) {
            "Наступного будильника немає"
        } else {
            var diff = next.timeInMinutes - nowMinutes
            if (diff <= 0) diff += 24 * 60
            "Наступний через ${diff / 60} год ${diff % 60} хв · ${formatMinutes(next.timeInMinutes)}"
        }
        binding.shiftChainSkip.backgroundTintList = android.content.res.ColorStateList.valueOf(requireContext().getProperPrimaryColor())
        binding.shiftChainSkip.setTextColor(0xFF14100B.toInt())
        binding.alarmFab.backgroundTintList = android.content.res.ColorStateList.valueOf(requireContext().getProperPrimaryColor())
        val appTypeface = binding.nextAlarmHeader.typeface
        listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3, binding.shiftChainSkip).forEach {
            it.typeface = appTypeface
        }
        binding.shiftChainAutoToggle.typeface = appTypeface
        val buttons = listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3)
        buttons.forEachIndexed { index, button ->
            button.text = "${index + 1} зміна"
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
        TimePickerDialog(
            requireContext(),
            { _, hourOfDay, minute ->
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
            },
            start / 60,
            start % 60,
            true
        ).show()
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
        val now = java.util.Calendar.getInstance()
        val nowMinutes = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        val enabled = alarms.filter { it.isEnabled }
        val next = enabled.filter { it.timeInMinutes > nowMinutes }.minByOrNull { it.timeInMinutes }
            ?: enabled.minByOrNull { it.timeInMinutes }
        binding.nextAlarmHeader.text = if (next == null) {
            "Наступного будильника немає"
        } else {
            var diff = next.timeInMinutes - nowMinutes
            if (diff <= 0) diff += 24 * 60
            "Наступний через ${diff / 60} год ${diff % 60} хв · ${formatMinutes(next.timeInMinutes)}"
        }
        binding.shiftChainSkip.backgroundTintList = android.content.res.ColorStateList.valueOf(requireContext().getProperPrimaryColor())
        binding.shiftChainSkip.setTextColor(0xFF14100B.toInt())
        binding.alarmFab.backgroundTintList = android.content.res.ColorStateList.valueOf(requireContext().getProperPrimaryColor())
        val appTypeface = binding.nextAlarmHeader.typeface
        listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3, binding.shiftChainSkip).forEach {
            it.typeface = appTypeface
        }
        binding.shiftChainAutoToggle.typeface = appTypeface
        val buttons = listOf(binding.shiftChain1, binding.shiftChain2, binding.shiftChain3)
        buttons.forEachIndexed { index, button ->
            val active = index + 1 == activeShift
            button.isSelected = false
            button.alpha = when {
                active -> 1f
                activeShift == null -> 0.6f
                else -> 0.4f
            }
            button.setTypeface(appTypeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (active) requireContext().getProperPrimaryColor() else 0xFF2A2E3A.toInt()
            )
            button.setTextColor(if (active) 0xFF14100B.toInt() else 0xFFF4F6FF.toInt())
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
