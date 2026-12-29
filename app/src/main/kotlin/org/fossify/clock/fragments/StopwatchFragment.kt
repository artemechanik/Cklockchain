package org.fossify.clock.fragments

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import androidx.core.graphics.ColorUtils
import android.graphics.Matrix
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.clock.R
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.adapters.StopwatchAdapter
import org.fossify.clock.databinding.FragmentStopwatchBinding
import org.fossify.clock.extensions.config
import org.fossify.clock.extensions.formatStopwatchTime
import org.fossify.clock.helpers.SORT_BY_LAP
import org.fossify.clock.helpers.SORT_BY_LAP_TIME
import org.fossify.clock.helpers.SORT_BY_TOTAL_TIME
import org.fossify.clock.helpers.STOPWATCH_LIVE_LAP_ID
import org.fossify.clock.helpers.Stopwatch
import org.fossify.clock.models.Lap
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beInvisibleIf
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.flipBit
import org.fossify.commons.extensions.getColoredBitmap
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.helpers.SORT_DESCENDING

class StopwatchFragment : Fragment() {

    private var stopwatchAdapter: StopwatchAdapter? = null
    private lateinit var binding: FragmentStopwatchBinding

    private var latestLapTime: Long = 0L
    private var latestTotalTime: Long = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val sorting = requireContext().config.stopwatchLapsSort
        Lap.sorting = sorting
        binding = FragmentStopwatchBinding.inflate(inflater, container, false).apply {
            stopwatchFragment.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    resizeDial(right - left, bottom - top)
                }
            }

            stopwatchTime.setOnClickListener {
                togglePlayPause()
            }

            stopwatchPlayPause.setOnClickListener {
                togglePlayPause()
            }

            stopwatchReset.setOnClickListener {
                resetStopwatch()
            }

            stopwatchSortingIndicator1.setOnClickListener { changeSorting(SORT_BY_LAP) }
            stopwatchSortingLabel1.setOnClickListener { changeSorting(SORT_BY_LAP) }

            stopwatchSortingIndicator2.setOnClickListener { changeSorting(SORT_BY_LAP_TIME) }
            stopwatchSortingLabel2.setOnClickListener { changeSorting(SORT_BY_LAP_TIME) }

            stopwatchSortingIndicator3.setOnClickListener { changeSorting(SORT_BY_TOTAL_TIME) }
            stopwatchSortingLabel3.setOnClickListener { changeSorting(SORT_BY_TOTAL_TIME) }

            stopwatchLap.setOnClickListener {
                setShowLaps(true)
                Stopwatch.lap()
                updateLaps()
                scrollToTop()
            }

            stopwatchAdapter = StopwatchAdapter(
                activity = activity as SimpleActivity,
                recyclerView = stopwatchList
            ) {
                if (it is Int) {
                    changeSorting(it)
                }
            }
            stopwatchList.adapter = stopwatchAdapter
        }

        updateSortingIndicators(sorting)
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        setupViews()
        Stopwatch.addUpdateListener(updateListener)
        updateLaps()
        if (Stopwatch.laps.isNotEmpty()) {
            updateSorting(Lap.sorting)
            setShowLaps(true)
        } else {
            setShowLaps(false)
        }

        if (requireContext().config.toggleStopwatch) {
            requireContext().config.toggleStopwatch = false
            startStopWatch()
        }
    }

    override fun onPause() {
        super.onPause()
        Stopwatch.removeUpdateListener(updateListener)
    }

    private fun setupViews() {
        val properPrimaryColor = requireContext().getProperPrimaryColor()
        val properTextColor = requireContext().getProperTextColor()
        binding.apply {
            requireContext().updateTextColors(stopwatchFragment)
            stopwatchFragment.setBackgroundColor(requireContext().getProperBackgroundColor())
            stopwatchTime.setTextColor(properTextColor)
            stopwatchDialScale.setPalette(properTextColor, properPrimaryColor)
            val dp = resources.displayMetrics.density
            listOf(stopwatchReset, stopwatchLap).forEach { button ->
                button.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke((1.5f * dp).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(properTextColor, 150))
                }
            }
            stopwatchPlayPause.background = resources.getColoredDrawableWithColor(
                drawableId = R.drawable.circle_background_filled,
                color = properPrimaryColor
            )
            stopwatchReset.applyColorFilter(properTextColor)
            stopwatchLap.applyColorFilter(properTextColor)
        }

        stopwatchAdapter?.apply {
            updatePrimaryColor()
            updateBackgroundColor(requireContext().getProperBackgroundColor())
            updateTextColor(properTextColor)
        }
    }

    private fun updateIcons(state: Stopwatch.State) {
        val drawableId =
            if (state == Stopwatch.State.RUNNING) {
                org.fossify.commons.R.drawable.ic_pause_vector
            } else {
                org.fossify.commons.R.drawable.ic_play_vector
            }

        val primary = ColorUtils.setAlphaComponent(requireContext().getProperPrimaryColor(), 255)
        val iconColor = if (ColorUtils.calculateContrast(Color.WHITE, primary) >= ColorUtils.calculateContrast(Color.BLACK, primary)) {
            Color.WHITE
        } else {
            Color.BLACK
        }
        binding.stopwatchPlayPause.contentDescription = getString(when (state) {
            Stopwatch.State.RUNNING -> R.string.clock_stopwatch_pause
            Stopwatch.State.PAUSED -> R.string.clock_stopwatch_resume
            Stopwatch.State.STOPPED -> R.string.start_stopwatch
        })

        binding.stopwatchPlayPause.setImageDrawable(
            resources.getColoredDrawableWithColor(
                drawableId = drawableId,
                color = iconColor
            )
        )
    }

    private fun resizeDial(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val dp = resources.displayMetrics.density
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val size = if (landscape) {
            minOf(width * 0.39f, height * 0.90f, 308f * dp)
        } else {
            minOf(width * 0.78f, height * 0.52f, 308f * dp)
        }.toInt().coerceAtLeast(1)
        binding.stopwatchDial.layoutParams = binding.stopwatchDial.layoutParams.apply {
            this.width = size
            this.height = size
        }
        binding.stopwatchTime.layoutParams = binding.stopwatchTime.layoutParams.apply {
            this.width = (size * 0.77f).toInt()
        }
    }

    private fun Long.dialTime(precise: Boolean): String {
        val formatted = formatStopwatchTime(precise)
        return if (this < 60000L) "00:" + formatted.padStart(if (precise) 6 else 4, '0') else formatted
    }

    private fun togglePlayPause() {
        (activity as SimpleActivity).handleNotificationPermission { granted ->
            if (granted) {
                Stopwatch.toggle()
            } else {
                PermissionRequiredDialog(
                    activity as SimpleActivity,
                    org.fossify.commons.R.string.allow_notifications_reminders,
                    { (activity as SimpleActivity).openNotificationSettings() })
            }
        }
    }

    private fun resetStopwatch() {
        Stopwatch.reset()
        latestLapTime = 0L
        latestTotalTime = 0L

        updateLaps()
        binding.apply {
            stopwatchReset.beGone()
            stopwatchLap.beGone()
            stopwatchTime.text = 0L.dialTime(false)
            stopwatchDialScale.setElapsedTime(0L)
            setShowLaps(false)
        }
    }

    private fun changeSorting(clickedValue: Int) {
        val sorting = if (Lap.sorting and clickedValue != 0) {
            Lap.sorting.flipBit(SORT_DESCENDING)
        } else {
            clickedValue or SORT_DESCENDING
        }
        updateSorting(sorting)
        scrollToTop()
    }

    private fun updateSorting(sorting: Int) {
        updateSortingIndicators(sorting)
        Lap.sorting = sorting
        requireContext().config.stopwatchLapsSort = sorting
        updateLaps()
    }

    private fun updateSortingIndicators(sorting: Int) {
        var bitmap = requireContext().resources.getColoredBitmap(
            resourceId = R.drawable.ic_sorting_triangle_vector,
            newColor = requireContext().getProperPrimaryColor()
        )
        binding.apply {
            stopwatchSortingIndicator1.beInvisibleIf(sorting and SORT_BY_LAP == 0)
            stopwatchSortingIndicator2.beInvisibleIf(sorting and SORT_BY_LAP_TIME == 0)
            stopwatchSortingIndicator3.beInvisibleIf(sorting and SORT_BY_TOTAL_TIME == 0)

            val activeIndicator = when {
                sorting and SORT_BY_LAP != 0 -> stopwatchSortingIndicator1
                sorting and SORT_BY_LAP_TIME != 0 -> stopwatchSortingIndicator2
                else -> stopwatchSortingIndicator3
            }

            if (sorting and SORT_DESCENDING == 0) {
                val matrix = Matrix()
                matrix.postScale(1f, -1f)
                bitmap =
                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }
            activeIndicator.setImageBitmap(bitmap)
        }
    }

    fun startStopWatch() {
        if (Stopwatch.state == Stopwatch.State.STOPPED) {
            togglePlayPause()
        }
    }

    private fun updateLaps() = viewLifecycleOwner.lifecycleScope.launch {
        stopwatchAdapter?.submitList(
            withContext(Dispatchers.Default) {
                val laps = ArrayList(Stopwatch.laps)
                if (laps.isNotEmpty() && Stopwatch.state != Stopwatch.State.STOPPED) {
                    laps += Lap(
                        id = STOPWATCH_LIVE_LAP_ID,
                        lapTime = latestLapTime,
                        totalTime = latestTotalTime
                    )
                }
                laps.sort()
                laps
            }
        )
    }

    private fun scrollToTop() {
        binding.stopwatchList.post {
            binding.stopwatchList.scrollToPosition(0)
        }
    }

    private fun setShowLaps(showLaps: Boolean) {
        binding.stopwatchSortingIndicatorsHolder.beVisibleIf(showLaps)
        binding.stopwatchList.beVisibleIf(showLaps)
    }

    private val updateListener = object : Stopwatch.UpdateListener {
        override fun onUpdate(totalTime: Long, lapTime: Long, useLongerMSFormat: Boolean) {
            binding.stopwatchTime.text = totalTime.dialTime(useLongerMSFormat)
            binding.stopwatchDialScale.setElapsedTime(totalTime)
            latestLapTime = lapTime
            latestTotalTime = totalTime
            // We just update the list everytime for simplicity.
            // dafa9e0ad88fdf77c19b91caec0683a3a87b8f50 would be more efficient.
            updateLaps()
        }

        override fun onStateChanged(state: Stopwatch.State) {
            updateIcons(state)
            binding.stopwatchLap.beVisibleIf(state == Stopwatch.State.RUNNING)
            binding.stopwatchReset.beVisibleIf(state != Stopwatch.State.STOPPED)
        }
    }
}
