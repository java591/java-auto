package com.javaauto.bridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

object PostActionHelper {
    private const val TAG = "PostActionHelper"
    private val mainHandler = Handler(Looper.getMainLooper())

    fun cancelPending() {
        mainHandler.removeCallbacksAndMessages(null)
    }

    /**
     * Runs configured post-start actions in order:
     * 1) Autoplay music app (in background without opening UI by default)
     * 2) Open 1st target app (optional explicit activity)
     * 3) Open 2nd target app (optional explicit activity)
     * Falls back to onNoAppLaunched so the service can return Home if desired.
     */
    fun runAfterToggle(
        context: Context,
        prefs: AppPrefs,
        onLog: (String) -> Unit,
        onNoAppLaunched: () -> Unit
    ) {
        cancelPending()
        val appContext = context.applicationContext
        val playMusic = prefs.autoPlayMusic
        val openFirstApp = prefs.openAppAfterToggle && prefs.launchAppPackage.isNotBlank()
        val openSecondApp = prefs.openSecondAppAfterToggle && prefs.secondLaunchAppPackage.isNotBlank()

        var nextDelayMs = 0L

        if (playMusic) {
            nextDelayMs += prefs.musicPlayDelayMs.coerceAtLeast(0L)
            val musicPkg = prefs.musicAppPackage.trim()
            val backgroundOnly = prefs.musicPlayInBackground
            val playPauseFallback = prefs.musicUsePlayPauseFallback
            mainHandler.postDelayed({
                triggerMusicPlay(appContext, musicPkg, backgroundOnly, playPauseFallback, onLog)
            }, nextDelayMs)
            nextDelayMs += if (musicPkg.isNotBlank() && !backgroundOnly) 1100L else 350L
        }

        if (openFirstApp) {
            val targetPkg = prefs.launchAppPackage.trim()
            val targetActivity = prefs.launchAppActivity.trim()
            nextDelayMs += prefs.launchAppDelayMs.coerceAtLeast(0L)
            mainHandler.postDelayed({
                val launched = launchApp(appContext, targetPkg, targetActivity, onLog)
                if (!launched && !openSecondApp) {
                    onNoAppLaunched()
                }
            }, nextDelayMs)
        }

        if (openSecondApp) {
            val secondPkg = prefs.secondLaunchAppPackage.trim()
            val secondActivity = prefs.secondLaunchAppActivity.trim()
            nextDelayMs += prefs.secondLaunchAppDelayMs.coerceAtLeast(0L)
            mainHandler.postDelayed({
                val launched = launchApp(appContext, secondPkg, secondActivity, onLog)
                if (!launched && !openFirstApp) {
                    onNoAppLaunched()
                }
            }, nextDelayMs)
        }

        if (!openFirstApp && !openSecondApp) {
            if (!playMusic) {
                onNoAppLaunched()
            } else {
                mainHandler.postDelayed({
                    onNoAppLaunched()
                }, nextDelayMs + 300L)
            }
        }
    }

    /**
     * Triggers music playback.
     * When backgroundOnly is true, no player activity is opened on screen — explicit
     * ACTION_MEDIA_BUTTON receiver broadcasts and AudioManager media keys are dispatched instead.
     */
    fun triggerMusicPlay(
        context: Context,
        musicPackage: String,
        backgroundOnly: Boolean = true,
        playPauseFallback: Boolean = true,
        onLog: (String) -> Unit
    ) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val eventTime = SystemClock.uptimeMillis()

        if (musicPackage.isBlank()) {
            dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
            onLog("Sent system media play command (background)")
            schedulePlayPauseFallbackIfSilent(audioManager, null, context, playPauseFallback, onLog)
            return
        }

        if (backgroundOnly) {
            val receiverCount = sendExplicitMediaButtonBroadcast(
                context,
                musicPackage,
                eventTime,
                KeyEvent.KEYCODE_MEDIA_PLAY
            )
            sendTargetedPlayBroadcast(context, musicPackage, eventTime, KeyEvent.KEYCODE_MEDIA_PLAY)
            dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
            if (receiverCount > 0) {
                onLog("Sent background play to $musicPackage ($receiverCount receiver(s), no screen opened)")
            } else {
                onLog("Sent background play key to $musicPackage (no screen opened)")
            }
            schedulePlayPauseFallbackIfSilent(audioManager, musicPackage, context, playPauseFallback, onLog)
            return
        }

        // Foreground mode (optional): wake the player UI first, then send play
        val launchIntent = context.packageManager.getLaunchIntentForPackage(musicPackage)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            try {
                context.startActivity(launchIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Could not launch music app: $musicPackage", e)
            }
        }

        mainHandler.postDelayed({
            sendExplicitMediaButtonBroadcast(context, musicPackage, SystemClock.uptimeMillis(), KeyEvent.KEYCODE_MEDIA_PLAY)
            sendTargetedPlayBroadcast(context, musicPackage, SystemClock.uptimeMillis(), KeyEvent.KEYCODE_MEDIA_PLAY)
            dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
            onLog("Sent autoplay command to $musicPackage")
        }, 900L)
    }

    private fun schedulePlayPauseFallbackIfSilent(
        audioManager: AudioManager?,
        musicPackage: String?,
        context: Context,
        enabled: Boolean,
        onLog: (String) -> Unit
    ) {
        if (!enabled || audioManager == null) return
        mainHandler.postDelayed({
            if (!audioManager.isMusicActive) {
                val now = SystemClock.uptimeMillis()
                if (!musicPackage.isNullOrBlank()) {
                    sendExplicitMediaButtonBroadcast(context, musicPackage, now, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                    sendTargetedPlayBroadcast(context, musicPackage, now, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                onLog("Audio still silent — sent Play/Pause fallback")
            }
        }, 650L)
    }

    fun launchApp(
        context: Context,
        targetPackage: String,
        targetActivity: String = "",
        onLog: (String) -> Unit
    ): Boolean {
        if (targetPackage.isBlank()) return false

        if (targetActivity.isNotBlank()) {
            val explicitIntent = Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(targetPackage, targetActivity)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            try {
                context.startActivity(explicitIntent)
                val shortName = targetActivity.substringAfterLast('.')
                onLog("Opened $targetPackage ($shortName)")
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to open activity $targetActivity, falling back to launcher", e)
                onLog("Activity launch failed — falling back to default launcher")
            }
        }

        val intent = context.packageManager.getLaunchIntentForPackage(targetPackage)
        if (intent == null) {
            onLog("App not found: $targetPackage")
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            onLog("Opened app: $targetPackage")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to open app: $targetPackage", e)
            onLog("Failed to open app: $targetPackage")
            false
        }
    }

    private fun dispatchMediaKeyEvent(audioManager: AudioManager?, keyCode: Int) {
        if (audioManager == null) return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now + 50, KeyEvent.ACTION_UP, keyCode, 0)
        audioManager.dispatchMediaKeyEvent(down)
        audioManager.dispatchMediaKeyEvent(up)
    }

    private fun sendExplicitMediaButtonBroadcast(
        context: Context,
        targetPackage: String,
        eventTime: Long,
        keyCode: Int
    ): Int {
        val queryIntent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(targetPackage)
        val receivers = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryBroadcastReceivers(
                    queryIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryBroadcastReceivers(queryIntent, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed querying media button receivers for $targetPackage", e)
            emptyList()
        }

        var sent = 0
        for (info in receivers) {
            val activityInfo = info.activityInfo ?: continue
            val component = ComponentName(activityInfo.packageName, activityInfo.name)
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val keyEvent = KeyEvent(eventTime, eventTime, action, keyCode, 0)
                val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    this.component = component
                    putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
                }
                try {
                    context.sendOrderedBroadcast(intent, null)
                } catch (e: Exception) {
                    Log.w(TAG, "Explicit media button failed for $component", e)
                }
            }
            sent++
        }
        return sent
    }

    private fun sendTargetedPlayBroadcast(
        context: Context,
        targetPackage: String,
        eventTime: Long,
        keyCode: Int
    ) {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val keyEvent = KeyEvent(eventTime, eventTime, action, keyCode, 0)
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                setPackage(targetPackage)
                putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
            }
            try {
                context.sendOrderedBroadcast(intent, null)
            } catch (e: Exception) {
                Log.w(TAG, "Targeted media button failed for $targetPackage", e)
            }
        }
    }
}
