package org.fossify.clock.adapters

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import org.fossify.clock.activities.SimpleActivity
import org.fossify.clock.databinding.ItemAddTimeZoneBinding
import org.fossify.clock.extensions.config
import org.fossify.clock.helpers.androidTimeZone
import org.fossify.clock.helpers.currentGmtOffset
import org.fossify.clock.helpers.currentLocalTime
import org.fossify.clock.helpers.localizedCityName
import org.fossify.clock.helpers.normalizeCitySearch
import org.fossify.clock.helpers.originalCityName
import org.fossify.clock.models.MyTimeZone
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import java.text.Collator

class SelectTimeZonesAdapter(val activity: SimpleActivity, timeZones: ArrayList<MyTimeZone>) :
    RecyclerView.Adapter<SelectTimeZonesAdapter.ViewHolder>() {

    private data class City(val zone: MyTimeZone, val name: String, val search: String)

    private val textColor = activity.getProperTextColor()
    private val backgroundColor = activity.getProperBackgroundColor()
    private val primaryColor = activity.getProperPrimaryColor()
    private val collator = Collator.getInstance(activity.resources.configuration.locales[0])
    private var now = System.currentTimeMillis()
    private val allCities = timeZones.map { zone ->
        val name = zone.localizedCityName(activity)
        val aliases = when (zone.zoneName) {
            "Europe/Kyiv" -> "Kyiv Kiev Київ Киев Kijów"
            "Europe/Warsaw" -> "Warsaw Warszawa Варшава"
            else -> ""
        }
        City(zone, name, normalizeCitySearch("$name ${zone.originalCityName()} ${zone.zoneName} $aliases"))
    }.sortedWith { first, second ->
        val comparison = first.zone.androidTimeZone().getOffset(now)
            .compareTo(second.zone.androidTimeZone().getOffset(now))
        if (comparison != 0) comparison else collator.compare(first.name, second.name)
    }
    private var visibleCities = allCities
    private var currentQuery = ""
    val selectedKeys = activity.config.selectedTimeZones.mapNotNull { it.toIntOrNull() }.toHashSet()

    @SuppressLint("NotifyDataSetChanged")
    fun filter(query: String) {
        currentQuery = query
        val normalized = normalizeCitySearch(query)
        visibleCities = allCities.filter {
            it.search.contains(normalized) || normalizeCitySearch(it.zone.currentGmtOffset(now)).contains(normalized)
        }
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun refreshTimes() {
        now = System.currentTimeMillis()
        filter(currentQuery)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemAddTimeZoneBinding.inflate(activity.layoutInflater, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val city = visibleCities[position]
        holder.bindView(city.zone, city.name)
    }

    override fun getItemCount() = visibleCities.size

    inner class ViewHolder(private val binding: ItemAddTimeZoneBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bindView(zone: MyTimeZone, name: String) {
            binding.apply {
                addTimeZoneTitle.text = name
                addTimeZoneTitle.setTextColor(textColor)
                addTimeZoneOffset.text = zone.currentGmtOffset(now)
                addTimeZoneOffset.setTextColor(ColorUtils.blendARGB(backgroundColor, textColor, 0.72f))
                addTimeZoneTime.text = zone.currentLocalTime(activity, now)
                addTimeZoneTime.setTextColor(textColor)
                addTimeZoneCheckbox.isChecked = selectedKeys.contains(zone.id)
                addTimeZoneCheckbox.setColors(textColor, primaryColor, backgroundColor)
                addTimeZoneHolder.setOnClickListener {
                    val position = bindingAdapterPosition
                    if (position != RecyclerView.NO_POSITION) {
                        val key = visibleCities[position].zone.id
                        if (!selectedKeys.add(key)) selectedKeys.remove(key)
                        notifyItemChanged(position)
                    }
                }
            }
        }
    }
}
