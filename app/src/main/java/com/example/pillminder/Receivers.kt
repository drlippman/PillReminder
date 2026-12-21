package com.example.pillminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fires when a countdown ends. If the reminder screen isn't showing, bring it up. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (!store.running || store.phase != Phase.COUNTDOWN) return
        if (RunActivity.isVisible) return  // the open screen starts the alarm itself
        Alarms.showNotification(context, store.pill)
    }
}

/** After the phone restarts, put the pending alarm back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val store = Store(context)
        if (!store.running) return
        when (store.phase) {
            Phase.COUNTDOWN ->
                if (store.endAt > System.currentTimeMillis()) Alarms.schedule(context, store.endAt)
                else Alarms.showNotification(context, store.pill)
            Phase.ALARM -> Alarms.showNotification(context, store.pill)
            else -> {}
        }
    }
}
