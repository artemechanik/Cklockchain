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
            shiftChain1.setOnClickListener { enableShiftChain(shift = 1, hour = 4) }
            shiftChain2.setOnClickListener { enableShiftChain(shift = 2, hour = 11) }
            shiftChain3.setOnClickListener { enableShiftChain(shift = 3, hour = 19) }
            alarmFab.setOnClickListener {
                val newAlarm = root.context.createNewAlarm(DEFAULT_ALARM_MINUTES, 0)
                newAlarm.isEnabled = true
                newAlarm.days = getTomorrowBit()
                openEditAlarm(newAlarm)
            }
        }

        setupAlarms()
    }

    private fun enableShiftChain(shift: Int, hour: Int) {
        val safeActivity = activity as? SimpleActivity ?: return
        safeActivity.handleFullScreenNotificationsPermission { granted ->
            if (!granted) {
                return@handleFullScreenNotificationsPermission
            }

            val context = requireContext()
            val label = "Cklockchain · ланцюг"
            val minutes = listOf(10, 15, 20, 30, 40, 50)
            val dayBit = if (hour * 60 + 10 > getCurrentDayMinutes()) TODAY_BIT else TOMORROW_BIT

            // One chain of six alarms total: the shift buttons only move its hour.
            // Old per-shift labels are adopted so earlier chains merge into this one.
            val chainAlarms = context.dbHelper.getAlarms().filter {
                it.label == label || it.label.matches(Regex("Cklockchain · [123] зміна"))
            }
            val chosen = minutes.mapNotNull { minute ->
                chainAlarms.filter { it.timeInMinutes % 60 == minute }
                    .sortedWith(compareByDescending<org.fossify.clock.models.Alarm> { it.isEnabled }
                        .thenBy { it.id })
                    .firstOrNull()
            }
            val extras = chainAlarms.filter { alarm -> chosen.none { it.id == alarm.id } }
            if (extras.isNotEmpty()) {
                context.dbHelper.deleteAlarms(ArrayList(extras))
            }

            val isActive = chosen.size == minutes.size &&
                chosen.all { it.isEnabled && it.timeInMinutes / 60 == hour }

            if (isActive) {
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
            minutes.forEach { minute ->
                val timeInMinutes = hour * 60 + minute
                val alarm = chosen.firstOrNull { it.timeInMinutes % 60 == minute }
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
            if (saved == minutes.size) {
                safeActivity.toast(
                    getString(
                        org.fossify.clock.R.string.shift_chain_enabled,
                        shift,
                        String.format("%02d:10", hour),
                        String.format("%02d:50", hour)
                    )
                )
            } else {
                safeActivity.toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun updateShiftChainButtons(alarms: ArrayList<org.fossify.clock.models.Alarm>) {
        val chain = alarms.filter {
            it.label == "Cklockchain · ланцюг" ||
                it.label.matches(Regex("Cklockchain · [123] зміна"))
        }
        val activeHour = if (chain.size >= 6 && chain.all { it.isEnabled }) {
            chain.map { it.timeInMinutes / 60 }.distinct().singleOrNull()
        } else {
            null
        }
        val buttons = listOf(
            binding.shiftChain1 to 4,
            binding.shiftChain2 to 11,
            binding.shiftChain3 to 19
        )
        buttons.forEach { (button, hour) ->
            val active = hour == activeHour
            button.isSelected = active
            button.alpha = if (activeHour == null || active) 1f else 0.45f
            button.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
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
