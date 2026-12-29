package org.fossify.clock.dialogs

import android.view.View
import android.view.WindowManager
import androidx.core.widget.doAfterTextChanged
import org.fossify.clock.R
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.adapters.SelectTimeZonesAdapter
import org.fossify.clock.databinding.DialogSelectTimeZonesBinding
import org.fossify.clock.extensions.config
import org.fossify.clock.helpers.getAllTimeZones
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.updateTextColors

class AddTimeZonesDialog(val activity: SimpleActivity, private val callback: () -> Unit) {
    private val binding = DialogSelectTimeZonesBinding.inflate(activity.layoutInflater)
    private val adapter = SelectTimeZonesAdapter(activity, getAllTimeZones())

    init {
        binding.selectTimeZonesList.adapter = adapter
        val metrics = activity.resources.displayMetrics
        val heightDp = (activity.resources.configuration.screenHeightDp * 0.44f).coerceIn(100f, 380f)
        binding.selectTimeZonesContent.layoutParams = binding.selectTimeZonesContent.layoutParams.apply {
            height = (heightDp * metrics.density).toInt()
        }
        activity.updateTextColors(binding.root)
        binding.selectTimeZonesSearch.setTextColor(activity.getProperTextColor())
        binding.selectTimeZonesSearch.doAfterTextChanged {
            adapter.filter(it?.toString().orEmpty())
            binding.selectTimeZonesEmpty.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
            binding.selectTimeZonesList.scrollToPosition(0)
        }

        activity.getAlertDialogBuilder()
            .setTitle(R.string.clock_add_city)
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this) { dialog ->
                    binding.root.requestFocus()
                    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    val refresh = object : Runnable {
                        override fun run() {
                            if (!binding.root.isAttachedToWindow) return
                            adapter.refreshTimes()
                            binding.root.postDelayed(this, 60000L - System.currentTimeMillis() % 60000L)
                        }
                    }
                    binding.root.post(refresh)
                }
            }
    }

    private fun dialogConfirmed() {
        activity.config.selectedTimeZones = adapter.selectedKeys.map { it.toString() }.toHashSet()
        callback()
    }
}
