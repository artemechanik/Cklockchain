package org.fossify.clock.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.clock.extensions.goAsync
import org.fossify.clock.helpers.ShiftChainAuto

/** Daily 21:00 schedule check for the shift chain. */
class ShiftChainReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        goAsync {
            ShiftChainAuto.applyForTomorrow(context)
            ShiftChainAuto.scheduleDailyCheck(context)
        }
    }
}
