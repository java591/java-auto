package com.javaauto.bridge

import android.content.Context

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("java_auto_prefs", Context.MODE_PRIVATE)

    var returnHome: Boolean
        get() = prefs.getBoolean(KEY_RETURN_HOME, true)
        set(value) = prefs.edit().putBoolean(KEY_RETURN_HOME, value).apply()

    var autoRunToggle: Boolean
        get() = prefs.getBoolean(KEY_AUTO_RUN_TOGGLE, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_RUN_TOGGLE, value).apply()

    var autoRunDelaySec: Int
        get() = prefs.getInt(KEY_AUTO_RUN_DELAY_SEC, 1)
        set(value) = prefs.edit().putInt(KEY_AUTO_RUN_DELAY_SEC, value.coerceIn(0, 10)).apply()

    var autoRunModeName: String
        get() = prefs.getString(KEY_AUTO_RUN_MODE, "SMART_AUTO") ?: "SMART_AUTO"
        set(value) = prefs.edit().putString(KEY_AUTO_RUN_MODE, value).apply()

    var serverReadyDelayMs: Long
        get() = prefs.getLong(KEY_SERVER_READY_DELAY, 1500L)
        set(value) = prefs.edit().putLong(KEY_SERVER_READY_DELAY, value.coerceAtLeast(0L)).apply()

    var showStatusToasts: Boolean
        get() = prefs.getBoolean(KEY_SHOW_STATUS_TOASTS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_STATUS_TOASTS, value).apply()

    var cycleDelayMs: Long
        get() = prefs.getLong(KEY_CYCLE_DELAY, 1200L)
        set(value) = prefs.edit().putLong(KEY_CYCLE_DELAY, value).apply()

    var stepDelayMs: Long
        get() = prefs.getLong(KEY_STEP_DELAY, 450L)
        set(value) = prefs.edit().putLong(KEY_STEP_DELAY, value).apply()

    var timeoutMs: Long
        get() = prefs.getLong(KEY_TIMEOUT, 12000L)
        set(value) = prefs.edit().putLong(KEY_TIMEOUT, value).apply()

    var startLabel: String
        get() = prefs.getString(KEY_START_LABEL, "Start head unit server") ?: "Start head unit server"
        set(value) = prefs.edit().putString(KEY_START_LABEL, value).apply()

    var stopLabel: String
        get() = prefs.getString(KEY_STOP_LABEL, "Stop head unit server") ?: "Stop head unit server"
        set(value) = prefs.edit().putString(KEY_STOP_LABEL, value).apply()

    var moreOptionsDesc: String
        get() = prefs.getString(KEY_MORE_OPTIONS, "More options") ?: "More options"
        set(value) = prefs.edit().putString(KEY_MORE_OPTIONS, value).apply()

    var autoPlayMusic: Boolean
        get() = prefs.getBoolean(KEY_AUTO_PLAY_MUSIC, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_PLAY_MUSIC, value).apply()

    var musicPlayInBackground: Boolean
        get() = prefs.getBoolean(KEY_MUSIC_BACKGROUND, true)
        set(value) = prefs.edit().putBoolean(KEY_MUSIC_BACKGROUND, value).apply()

    var musicUsePlayPauseFallback: Boolean
        get() = prefs.getBoolean(KEY_MUSIC_PLAY_PAUSE_FALLBACK, true)
        set(value) = prefs.edit().putBoolean(KEY_MUSIC_PLAY_PAUSE_FALLBACK, value).apply()

    var musicAppPackage: String
        get() = prefs.getString(KEY_MUSIC_APP_PACKAGE, "com.spotify.music") ?: "com.spotify.music"
        set(value) = prefs.edit().putString(KEY_MUSIC_APP_PACKAGE, value).apply()

    var musicPlayDelayMs: Long
        get() = prefs.getLong(KEY_MUSIC_PLAY_DELAY, 600L)
        set(value) = prefs.edit().putLong(KEY_MUSIC_PLAY_DELAY, value.coerceAtLeast(0L)).apply()

    var openAppAfterToggle: Boolean
        get() = prefs.getBoolean(KEY_OPEN_APP_AFTER_TOGGLE, false)
        set(value) = prefs.edit().putBoolean(KEY_OPEN_APP_AFTER_TOGGLE, value).apply()

    var launchAppPackage: String
        get() = prefs.getString(KEY_LAUNCH_APP_PACKAGE, "com.andrerinas.headunitrevived") ?: "com.andrerinas.headunitrevived"
        set(value) = prefs.edit().putString(KEY_LAUNCH_APP_PACKAGE, value).apply()

    var launchAppActivity: String
        get() = prefs.getString(KEY_LAUNCH_APP_ACTIVITY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAUNCH_APP_ACTIVITY, value).apply()

    var launchAppDelayMs: Long
        get() = prefs.getLong(KEY_LAUNCH_APP_DELAY, 600L)
        set(value) = prefs.edit().putLong(KEY_LAUNCH_APP_DELAY, value.coerceAtLeast(0L)).apply()

    var openSecondAppAfterToggle: Boolean
        get() = prefs.getBoolean(KEY_OPEN_SECOND_APP_AFTER_TOGGLE, false)
        set(value) = prefs.edit().putBoolean(KEY_OPEN_SECOND_APP_AFTER_TOGGLE, value).apply()

    var secondLaunchAppPackage: String
        get() = prefs.getString(KEY_SECOND_LAUNCH_APP_PACKAGE, "com.google.android.apps.maps") ?: "com.google.android.apps.maps"
        set(value) = prefs.edit().putString(KEY_SECOND_LAUNCH_APP_PACKAGE, value).apply()

    var secondLaunchAppActivity: String
        get() = prefs.getString(KEY_SECOND_LAUNCH_APP_ACTIVITY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SECOND_LAUNCH_APP_ACTIVITY, value).apply()

    var secondLaunchAppDelayMs: Long
        get() = prefs.getLong(KEY_SECOND_LAUNCH_APP_DELAY, 1200L)
        set(value) = prefs.edit().putLong(KEY_SECOND_LAUNCH_APP_DELAY, value.coerceAtLeast(0L)).apply()

    fun getAutoRunCommand(): AutomationCommand =
        AutomationCommand.entries.firstOrNull { it.name == autoRunModeName } ?: AutomationCommand.SMART_AUTO

    companion object {
        private const val KEY_RETURN_HOME = "return_home"
        private const val KEY_AUTO_RUN_TOGGLE = "auto_run_toggle"
        private const val KEY_AUTO_RUN_DELAY_SEC = "auto_run_delay_sec"
        private const val KEY_AUTO_RUN_MODE = "auto_run_mode"
        private const val KEY_SERVER_READY_DELAY = "server_ready_delay_ms"
        private const val KEY_SHOW_STATUS_TOASTS = "show_status_toasts"
        private const val KEY_CYCLE_DELAY = "cycle_delay_ms"
        private const val KEY_STEP_DELAY = "step_delay_ms"
        private const val KEY_TIMEOUT = "timeout_ms"
        private const val KEY_START_LABEL = "start_label"
        private const val KEY_STOP_LABEL = "stop_label"
        private const val KEY_MORE_OPTIONS = "more_options_desc"
        private const val KEY_AUTO_PLAY_MUSIC = "auto_play_music"
        private const val KEY_MUSIC_BACKGROUND = "music_play_in_background"
        private const val KEY_MUSIC_PLAY_PAUSE_FALLBACK = "music_use_play_pause_fallback"
        private const val KEY_MUSIC_APP_PACKAGE = "music_app_package"
        private const val KEY_MUSIC_PLAY_DELAY = "music_play_delay_ms"
        private const val KEY_OPEN_APP_AFTER_TOGGLE = "open_app_after_toggle"
        private const val KEY_LAUNCH_APP_PACKAGE = "launch_app_package"
        private const val KEY_LAUNCH_APP_ACTIVITY = "launch_app_activity"
        private const val KEY_LAUNCH_APP_DELAY = "launch_app_delay_ms"
        private const val KEY_OPEN_SECOND_APP_AFTER_TOGGLE = "open_second_app_after_toggle"
        private const val KEY_SECOND_LAUNCH_APP_PACKAGE = "second_launch_app_package"
        private const val KEY_SECOND_LAUNCH_APP_ACTIVITY = "second_launch_app_activity"
        private const val KEY_SECOND_LAUNCH_APP_DELAY = "second_launch_app_delay_ms"
    }
}
