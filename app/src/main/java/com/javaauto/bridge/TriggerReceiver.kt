package com.javaauto.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val service = HeadUnitAccessibilityService.instance ?: return

        val command = AutomationCommand.fromAction(intent.action)
        service.trigger(command)
    }
}
