package org.fossify.clock.helpers

import android.content.Context
import android.icu.text.TimeZoneNames
import org.fossify.clock.R
import org.fossify.clock.extensions.getFormattedTime
import org.fossify.clock.models.MyTimeZone
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

fun MyTimeZone.androidTimeZone(): TimeZone {
    val zone = TimeZone.getTimeZone(zoneName)
    // Older Android tzdata uses the previous IANA identifier for Kyiv.
    return if (zoneName == "Europe/Kyiv" && zone.id == "GMT") {
        TimeZone.getTimeZone("Europe/Kiev")
    } else {
        zone
    }
}

fun MyTimeZone.originalCityName() = title.substringAfter(' ').trim()

fun MyTimeZone.localizedCityName(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return when (zoneName) {
        "Europe/Kyiv" -> context.getString(R.string.clock_city_kyiv)
        "Europe/Warsaw" -> context.getString(R.string.clock_city_warsaw)
        "Etc/Greenwich" -> context.getString(R.string.clock_city_greenwich)
        else -> if (locale.language == "en") {
            originalCityName()
        } else {
            TimeZoneNames.getInstance(locale).getExemplarLocationName(zoneName)
                ?.takeIf { it.isNotBlank() } ?: originalCityName()
        }
    }
}

fun MyTimeZone.currentGmtOffset(now: Long): String {
    val offset = androidTimeZone().getOffset(now) / 60000
    val absolute = kotlin.math.abs(offset)
    return String.format(Locale.ROOT, "GMT%s%02d:%02d", if (offset < 0) "-" else "+", absolute / 60, absolute % 60)
}

fun MyTimeZone.currentLocalTime(context: Context, now: Long): CharSequence {
    val calendar = Calendar.getInstance(androidTimeZone()).apply { timeInMillis = now }
    val seconds = calendar.get(Calendar.HOUR_OF_DAY) * 3600 + calendar.get(Calendar.MINUTE) * 60
    return context.getFormattedTime(seconds, false, false)
}

fun normalizeCitySearch(value: String): String =
    Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace('ł', 'l')
        .trim()
