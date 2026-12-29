package com.javaauto.bridge

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HeadUnitAccessibilityService : AccessibilityService() {

    private enum class Step {
        IDLE,
        OPENING_AA_SETTINGS,
        FINDING_OVERFLOW_MENU,
        INSPECTING_MENU,
        WAITING_CYCLE_DELAY,
        REOPENING_OVERFLOW_MENU,
        STARTING_AFTER_CYCLE,
        WAITING_TO_VERIFY,
        VERIFY_OPEN_MENU,
        VERIFY_CHECK_ITEM
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: AppPrefs

    private var activeCommand: AutomationCommand = AutomationCommand.SMART_AUTO
    private var step: Step = Step.IDLE
    private var actionInFlight: Boolean = false
    private var lastServerState: Boolean? = null
    private var startAttempts: Int = 0
    private var pendingSummary: String = "Head unit server started"
    private var pendingPostActionRunnable: Runnable? = null

    private val timeoutRunnable = Runnable {
        if (step != Step.IDLE) {
            emitLog("Timed out while at step: ${step.name}")
            if (prefs.showStatusToasts) {
                Toast.makeText(this, "Java Auto: timed out", Toast.LENGTH_SHORT).show()
            }
            resetState()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = AppPrefs(this)
        instance = this
        emitLog("Accessibility service connected")
    }

    override fun onDestroy() {
        cancelPendingPostActions()
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {
        emitLog("Accessibility service interrupted")
        cancelPendingPostActions()
        resetState()
    }

    /**
     * Public entry point called from MainActivity, Quick Settings Tile, or BroadcastReceiver.
     */
    fun trigger(command: AutomationCommand) {
        if (step != Step.IDLE) {
            emitLog("Busy running ${activeCommand.displayName}, ignoring duplicate trigger")
            return
        }

        cancelPendingPostActions()
        activeCommand = command
        actionInFlight = false
        startAttempts = 0
        pendingSummary = "Head unit server started"

        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, maxOf(prefs.timeoutMs, 22000L))

        emitLog("Starting: ${activeCommand.displayName}")
        step = Step.OPENING_AA_SETTINGS
        launchAndroidAutoSettings()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (step == Step.IDLE || event == null) return

        val pkgName = event.packageName?.toString() ?: return
        if (pkgName != AA_PACKAGE && pkgName != SETTINGS_PACKAGE) return

        val root = rootInActiveWindow ?: return
        if (!actionInFlight) {
            processCurrentWindow(root, pkgName)
        }
    }

    private fun processCurrentWindow(root: AccessibilityNodeInfo, pkgName: String) {
        when (step) {
            Step.OPENING_AA_SETTINGS, Step.FINDING_OVERFLOW_MENU -> {
                if (pkgName == AA_PACKAGE) {
                    if (findOverflowButton(root) != null) {
                        step = Step.INSPECTING_MENU
                        scheduleClick(
                            logMessage = "Tapped overflow menu (${prefs.moreOptionsDesc})",
                            finder = { findOverflowButton(it) },
                            onFailure = { step = Step.FINDING_OVERFLOW_MENU }
                        )
                    }
                } else if (pkgName == SETTINGS_PACKAGE) {
                    // Fallback: if system Settings opened, tap the "Android Auto" row
                    if (findNodeByText(root, "Android Auto") != null) {
                        scheduleClick(
                            logMessage = "Opened Android Auto from Settings",
                            finder = { findNodeByText(it, "Android Auto") }
                        )
                    }
                }
            }

            Step.INSPECTING_MENU -> {
                val startNode = findNodeByText(root, prefs.startLabel)
                val stopNode = findNodeByText(root, prefs.stopLabel)

                if (startNode != null) {
                    lastServerState = false
                    emitLog("Detected stopped state (found \"${prefs.startLabel}\")")
                    attemptStartServer("Head unit server started")
                    return
                }

                if (stopNode != null) {
                    lastServerState = true
                    emitLog("Detected running state (found \"${prefs.stopLabel}\")")
                    when (activeCommand) {
                        AutomationCommand.ENSURE_ON -> {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            finishAutomation(
                                summary = "Already running — left on",
                                serverIsRunning = true,
                                justStarted = false
                            )
                        }

                        AutomationCommand.TOGGLE -> {
                            scheduleClick(
                                logMessage = "Stopped head unit server",
                                finder = { findNodeByText(it, prefs.stopLabel) },
                                onSuccess = {
                                    lastServerState = false
                                    finishAutomation(
                                        summary = "Head unit server stopped",
                                        serverIsRunning = false,
                                        justStarted = false
                                    )
                                },
                                onFailure = {
                                    emitLog("Could not click stop button — aborting")
                                    resetState()
                                }
                            )
                        }

                        AutomationCommand.SMART_AUTO -> {
                            emitLog("Server already running — restarting cleanly (no port probe so OpenHeadunit stays clear)")
                            stopThenRestartServer("Head unit server restarted cleanly")
                        }

                        AutomationCommand.CYCLE -> {
                            stopThenRestartServer("Head unit server cycled (off then on)")
                        }
                    }
                }
            }

            Step.REOPENING_OVERFLOW_MENU -> {
                if (findOverflowButton(root) != null) {
                    step = Step.STARTING_AFTER_CYCLE
                    scheduleClick(
                        logMessage = "Re-opened overflow menu",
                        finder = { findOverflowButton(it) },
                        onFailure = { step = Step.REOPENING_OVERFLOW_MENU }
                    )
                }
            }

            Step.STARTING_AFTER_CYCLE -> {
                if (findNodeByText(root, prefs.startLabel) != null) {
                    attemptStartServer("Head unit server cycled (off then on)")
                }
            }

            Step.VERIFY_OPEN_MENU -> {
                if (findOverflowButton(root) != null) {
                    step = Step.VERIFY_CHECK_ITEM
                    scheduleClick(
                        logMessage = "Opened overflow menu to verify server started",
                        finder = { findOverflowButton(it) },
                        onFailure = { step = Step.VERIFY_OPEN_MENU }
                    )
                }
            }

            Step.VERIFY_CHECK_ITEM -> {
                val stopNode = findNodeByText(root, prefs.stopLabel)
                val startNode = findNodeByText(root, prefs.startLabel)

                if (stopNode != null) {
                    lastServerState = true
                    emitLog("Verified server is running (found \"${prefs.stopLabel}\")")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    finishAutomation(
                        summary = pendingSummary,
                        serverIsRunning = true,
                        justStarted = true
                    )
                    return
                }

                if (startNode != null) {
                    if (startAttempts < MAX_START_ATTEMPTS) {
                        emitLog("Server still stopped — retrying start")
                        attemptStartServer(pendingSummary)
                    } else {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        emitLog("Failed to confirm server started after $MAX_START_ATTEMPTS attempts — skipping music/app launch")
                        if (prefs.showStatusToasts) {
                            Toast.makeText(
                                this,
                                "Server did not start — skipped app launch",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        resetState()
                    }
                }
            }

            Step.WAITING_CYCLE_DELAY, Step.WAITING_TO_VERIFY, Step.IDLE -> Unit
        }
    }

    private fun stopThenRestartServer(restartSummary: String) {
        pendingSummary = restartSummary
        step = Step.WAITING_CYCLE_DELAY
        scheduleClick(
            logMessage = "Stopped server for restart",
            finder = { findNodeByText(it, prefs.stopLabel) },
            onSuccess = {
                lastServerState = false
                emitLog("Waiting ${prefs.cycleDelayMs} ms before restarting...")
                handler.postDelayed({
                    step = Step.REOPENING_OVERFLOW_MENU
                    val freshRoot = rootInActiveWindow
                    if (freshRoot != null) {
                        processCurrentWindow(freshRoot, AA_PACKAGE)
                    }
                }, prefs.cycleDelayMs)
            },
            onFailure = {
                emitLog("Could not stop server — retrying")
                step = Step.INSPECTING_MENU
            }
        )
    }

    private fun attemptStartServer(summaryOnSuccess: String) {
        startAttempts++
        pendingSummary = summaryOnSuccess
        step = Step.WAITING_TO_VERIFY

        scheduleClick(
            logMessage = "Tapped \"${prefs.startLabel}\" (attempt $startAttempts)",
            finder = { findNodeByText(it, prefs.startLabel) },
            onSuccess = {
                emitLog("Waiting ${VERIFY_WAIT_MS} ms to verify server started...")
                handler.postDelayed({
                    if (step != Step.WAITING_TO_VERIFY) return@postDelayed
                    step = Step.VERIFY_OPEN_MENU
                    val freshRoot = rootInActiveWindow
                    if (freshRoot != null) {
                        processCurrentWindow(freshRoot, AA_PACKAGE)
                    }
                }, VERIFY_WAIT_MS)
            },
            onFailure = {
                if (startAttempts < MAX_START_ATTEMPTS) {
                    emitLog("Start click failed — re-opening menu to retry")
                    step = Step.FINDING_OVERFLOW_MENU
                } else {
                    emitLog("Could not click start button — skipping music/app launch")
                    resetState()
                }
            }
        )
    }

    private fun scheduleClick(
        logMessage: String,
        finder: (AccessibilityNodeInfo) -> AccessibilityNodeInfo?,
        onSuccess: (() -> Unit)? = null,
        onFailure: (() -> Unit)? = null
    ) {
        actionInFlight = true
        handler.postDelayed({
            val freshRoot = rootInActiveWindow
            val freshNode = freshRoot?.let { finder(it) }
            val clicked = if (freshNode != null) {
                val ancestor = findClickableAncestor(freshNode)
                (ancestor?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) ||
                    freshNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } else {
                false
            }
            emitLog(if (clicked) logMessage else "Click failed: $logMessage")
            actionInFlight = false
            if (clicked) {
                onSuccess?.invoke()
            } else {
                onFailure?.invoke()
            }
        }, prefs.stepDelayMs)
    }

    private fun finishAutomation(
        summary: String,
        serverIsRunning: Boolean,
        justStarted: Boolean
    ) {
        emitLog(summary)
        if (prefs.showStatusToasts) {
            Toast.makeText(this, summary, Toast.LENGTH_SHORT).show()
        }

        resetState()

        val hasPostActions = prefs.autoPlayMusic ||
            (prefs.openAppAfterToggle && prefs.launchAppPackage.isNotBlank()) ||
            (prefs.openSecondAppAfterToggle && prefs.secondLaunchAppPackage.isNotBlank())

        if (hasPostActions && !serverIsRunning) {
            emitLog("Server is stopped — waiting until server is back on before launching music/apps")
            if (prefs.returnHome) {
                handler.postDelayed({
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }, 300L)
            }
            return
        }

        if (hasPostActions && serverIsRunning) {
            cancelPendingPostActions()
            val settleMs = if (justStarted) prefs.serverReadyDelayMs.coerceAtLeast(0L) else 0L
            if (settleMs > 0L) {
                emitLog("Waiting ${settleMs} ms for server to settle before running post-start actions (no port probe)...")
            }
            val runnable = Runnable {
                pendingPostActionRunnable = null
                PostActionHelper.runAfterToggle(
                    context = this,
                    prefs = prefs,
                    onLog = { emitLog(it) },
                    onNoAppLaunched = {
                        if (prefs.returnHome) {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                        }
                    }
                )
            }
            pendingPostActionRunnable = runnable
            handler.postDelayed(runnable, settleMs)
            return
        }

        if (prefs.returnHome) {
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
            }, 300L)
        }
    }

    private fun cancelPendingPostActions() {
        pendingPostActionRunnable?.let { handler.removeCallbacks(it) }
        pendingPostActionRunnable = null
        PostActionHelper.cancelPending()
    }

    private fun resetState() {
        handler.removeCallbacks(timeoutRunnable)
        step = Step.IDLE
        actionInFlight = false
    }

    private fun launchAndroidAutoSettings() {
        val candidates = buildList {
            add(
                Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                    setPackage(AA_PACKAGE)
                }
            )
            add(
                Intent(Intent.ACTION_VIEW).apply {
                    component = ComponentName(
                        AA_PACKAGE,
                        "com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity"
                    )
                }
            )
            add(
                Intent().apply {
                    component = ComponentName(
                        AA_PACKAGE,
                        "com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity"
                    )
                }
            )
            packageManager.getLaunchIntentForPackage(AA_PACKAGE)?.let { add(it) }
            add(
                Intent().apply {
                    component = ComponentName(
                        AA_PACKAGE,
                        "com.google.android.projection.gearhead.companion.settings.SettingsActivity"
                    )
                }
            )
            add(Intent(Settings.ACTION_SETTINGS))
        }

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val label = intent.component?.shortClassName ?: intent.action ?: "intent"
            try {
                startActivity(intent)
                step = Step.FINDING_OVERFLOW_MENU
                emitLog("Launched $label")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Launch attempt failed for $label", e)
            }
        }

        emitLog("Could not open Android Auto settings")
        resetState()
    }

    private fun findOverflowButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val candidates = listOf(prefs.moreOptionsDesc, "More options", "More", "Options")
        for (label in candidates) {
            val match = findNodeByContentDesc(root, label)
            if (match != null) return match
        }
        // Fallback: check common AppCompat overflow view ID
        val byId = root.findAccessibilityNodeInfosByViewId("android:id/overflow_menu_button")
        if (!byId.isNullOrEmpty()) return byId.first()
        return null
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, target: String): AccessibilityNodeInfo? {
        val nodes = root.findAccessibilityNodeInfosByText(target)
        return nodes.firstOrNull { node ->
            val t = node.text?.toString()?.trim() ?: return@firstOrNull false
            t.equals(target, ignoreCase = true) || t.contains(target, ignoreCase = true)
        }
    }

    private fun findNodeByContentDesc(
        node: AccessibilityNodeInfo,
        target: String
    ): AccessibilityNodeInfo? {
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() &&
            (desc.equals(target, ignoreCase = true) || desc.contains(target, ignoreCase = true))
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeByContentDesc(child, target)
            if (found != null) return found
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }

    companion object {
        private const val TAG = "HeadUnitA11y"
        private const val AA_PACKAGE = "com.google.android.projection.gearhead"
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val VERIFY_WAIT_MS = 1200L
        private const val SERVER_READY_DELAY_MS = 1500L
        private const val MAX_START_ATTEMPTS = 3

        @Volatile
        var instance: HeadUnitAccessibilityService? = null
            private set

        private val logBuffer = ArrayDeque<String>(24)
        var onLogUpdated: ((List<String>) -> Unit)? = null

        fun isServiceEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = "${context.packageName}/${HeadUnitAccessibilityService::class.java.name}"
            val shortName = "${context.packageName}/.${HeadUnitAccessibilityService::class.java.simpleName}"
            return enabled.contains(expected, ignoreCase = true) ||
                enabled.contains(shortName, ignoreCase = true)
        }

        fun getLogs(): List<String> = synchronized(logBuffer) { logBuffer.toList() }

        private fun emitLog(message: String) {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val line = "[$stamp] $message"
            Log.d(TAG, line)
            val snapshot = synchronized(logBuffer) {
                logBuffer.addFirst(line)
                while (logBuffer.size > 20) logBuffer.removeLast()
                logBuffer.toList()
            }
            Handler(Looper.getMainLooper()).post {
                onLogUpdated?.invoke(snapshot)
            }
        }
    }
}
