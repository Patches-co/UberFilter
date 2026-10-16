package com.example.corridafilter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Recebe o toque no botão da notificação e liga/desliga o filtro. */
class ToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationHelper.ACTION_TOGGLE) return
        val prefs = Prefs(context)
        if (!prefs.accessibilityDisclosureAccepted) {
            prefs.enabled = false
            NotificationHelper.update(context)
            return
        }
        prefs.enabled = !prefs.enabled
        NotificationHelper.update(context)
    }
}
