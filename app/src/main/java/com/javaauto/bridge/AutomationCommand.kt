package com.javaauto.bridge

enum class AutomationCommand(val displayName: String) {
    /** Starts server if stopped; if already running, stops and restarts it cleanly without probing port 5277. */
    SMART_AUTO("Smart Auto (Start / Restart)"),

    /** Starts the server only if it is currently stopped. */
    ENSURE_ON("Ensure On"),

    /** Flips the server state: starts if stopped, stops if running. */
    TOGGLE("Toggle On / Off"),

    /** If already running, stops the server, pauses briefly, and starts it back up. */
    CYCLE("Cycle (Off then On)");

    companion object {
        fun fromAction(action: String?): AutomationCommand = when (action) {
            ACTION_SMART_AUTO -> SMART_AUTO
            ACTION_ENSURE_ON -> ENSURE_ON
            ACTION_TOGGLE -> TOGGLE
            ACTION_CYCLE -> CYCLE
            else -> SMART_AUTO
        }

        const val ACTION_SMART_AUTO = "com.javaauto.bridge.ACTION_SMART_AUTO"
        const val ACTION_ENSURE_ON = "com.javaauto.bridge.ACTION_ENSURE_ON"
        const val ACTION_TOGGLE = "com.javaauto.bridge.ACTION_TOGGLE"
        const val ACTION_CYCLE = "com.javaauto.bridge.ACTION_CYCLE"
    }
}
