package com.javaauto.bridge

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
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
    private var prefs: AppPrefs? = null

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
            if (ensurePrefs().showStatusToasts) {
                Toast.makeText(this, "Java Auto: timed out", Toast.LENGTH_SHORT).show()
            }
            resetState()
        }
    }

    private fun ensurePrefs(): AppPrefs {
        return prefs ?: AppPrefs(this).also { prefs = it }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            prefs = AppPrefs(this)
            instance = this
            notifyConnectionChanged(true)
            emitLog("Accessibility service connected")
        } catch (e: Exception) {
            Log.e(TAG, "Error during onServiceConnected", e)
        }
    }

    override fun onRebind(intent: Intent?) {
        super.onRebind(intent)
        prefs = AppPrefs(this)
        instance = this
        notifyConnectionChanged(true)
        emitLog("Accessibility service rebound")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        emitLog("Accessibility service unbound by system")
        cancelPendingPostActions()
        resetState()
        if (instance === this) instance = null
        notifyConnectionChanged(false)
        return true
    }

    override fun onDestroy() {
        cancelPendingPostActions()
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        notifyConnectionChanged(false)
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

        val currentPrefs = ensurePrefs()
        cancelPendingPostActions()
        activeCommand = command
        actionInFlight = false
        startAttempts = 0
        pendingSummary = "Head unit server started"

        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, maxOf(currentPrefs.timeoutMs, 22000L))

        emitLog("Starting: ${activeCommand.displayName}")
        step = Step.OPENING_AA_SETTINGS
        launchAndroidAutoSettings()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (step == Step.IDLE || event == null) return

        try {
            val pkgName = event.packageName?.toString() ?: return
            if (pkgName != AA_PACKAGE && pkgName != SETTINGS_PACKAGE) return

            val root = rootInActiveWindow ?: return
            if (!actionInFlight) {
                processCurrentWindow(root, pkgName)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Ignored accessibility event error to keep service alive", e)
        }
    }

    private fun processCurrentWindow(root: AccessibilityNodeInfo, pkgName: String) {
        val currentPrefs = ensurePrefs()
        when (step) {
            Step.OPENING_AA_SETTINGS, Step.FINDING_OVERFLOW_MENU -> {
                if (pkgName == AA_PACKAGE) {
                    if (findOverflowButton(root) != null) {
                        step = Step.INSPECTING_MENU
                        scheduleClick(
                            logMessage = "Tapped overflow menu (${currentPrefs.moreOptionsDesc})",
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
                val startNode = findNodeByText(root, currentPrefs.startLabel)
                val stopNode = findNodeByText(root, currentPrefs.stopLabel)

                if (startNode != null) {
                    lastServerState = false
                    emitLog("Detected stopped state (found \"${currentPrefs.startLabel}\")")
                    attemptStartServer("Head unit server started")
                    return
                }

                if (stopNode != null) {
                    lastServerState = true
                    emitLog("Detected running state (found \"${currentPrefs.stopLabel}\")")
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
                                finder = { findNodeByText(it, currentPrefs.stopLabel) },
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
                if (findNodeByText(root, currentPrefs.startLabel) != null) {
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
                val stopNode = findNodeByText(root, currentPrefs.stopLabel)
                val startNode = findNodeByText(root, currentPrefs.startLabel)

                if (stopNode != null) {
                    lastServerState = true
                    emitLog("Verified server is running (found \"${currentPrefs.stopLabel}\")")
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
                        if (currentPrefs.showStatusToasts) {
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
        val currentPrefs = ensurePrefs()
        pendingSummary = restartSummary
        step = Step.WAITING_CYCLE_DELAY
        scheduleClick(
            logMessage = "Stopped server for restart",
            finder = { findNodeByText(it, currentPrefs.stopLabel) },
            onSuccess = {
                lastServerState = false
                emitLog("Waiting ${currentPrefs.cycleDelayMs} ms before restarting...")
                handler.postDelayed({
                    try {
                        step = Step.REOPENING_OVERFLOW_MENU
                        val freshRoot = rootInActiveWindow
                        if (freshRoot != null) {
                            processCurrentWindow(freshRoot, AA_PACKAGE)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Error reopening menu after cycle delay", e)
                    }
                }, currentPrefs.cycleDelayMs)
            },
            onFailure = {
                emitLog("Could not stop server — retrying")
                step = Step.INSPECTING_MENU
            }
        )
    }

    private fun attemptStartServer(summaryOnSuccess: String) {
        val currentPrefs = ensurePrefs()
        startAttempts++
        pendingSummary = summaryOnSuccess
        step = Step.WAITING_TO_VERIFY

        scheduleClick(
            logMessage = "Tapped \"${currentPrefs.startLabel}\" (attempt $startAttempts)",
            finder = { findNodeByText(it, currentPrefs.startLabel) },
            onSuccess = {
                emitLog("Waiting ${VERIFY_WAIT_MS} ms to verify server started...")
                handler.postDelayed({
                    try {
                        if (step != Step.WAITING_TO_VERIFY) return@postDelayed
                        step = Step.VERIFY_OPEN_MENU
                        val freshRoot = rootInActiveWindow
                        if (freshRoot != null) {
                            processCurrentWindow(freshRoot, AA_PACKAGE)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Error verifying server start", e)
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
        val currentPrefs = ensurePrefs()
        actionInFlight = true
        handler.postDelayed({
            val clicked = try {
                val freshRoot = rootInActiveWindow
                val freshNode = freshRoot?.let { finder(it) }
                if (freshNode != null) {
                    val ancestor = findClickableAncestor(freshNode)
                    (ancestor?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) ||
                        freshNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } else {
                    false
                }
            } catch (e: Exception) {
                Log.w(TAG, "Click failed safely: $logMessage", e)
                false
            }
            emitLog(if (clicked) logMessage else "Click failed: $logMessage")
            actionInFlight = false
            if (clicked) {
                onSuccess?.invoke()
            } else {
                onFailure?.invoke()
            }
        }, currentPrefs.stepDelayMs)
    }

    private fun finishAutomation(
        summary: String,
        serverIsRunning: Boolean,
        justStarted: Boolean
    ) {
        val currentPrefs = ensurePrefs()
        emitLog(summary)
        if (currentPrefs.showStatusToasts) {
            Toast.makeText(this, summary, Toast.LENGTH_SHORT).show()
        }

        resetState()

        val hasPostActions = currentPrefs.autoPlayMusic ||
            (currentPrefs.openAppAfterToggle && currentPrefs.launchAppPackage.isNotBlank()) ||
            (currentPrefs.openSecondAppAfterToggle && currentPrefs.secondLaunchAppPackage.isNotBlank())

        if (hasPostActions && !serverIsRunning) {
            emitLog("Server is stopped — waiting until server is back on before launching music/apps")
            if (currentPrefs.returnHome) {
                handler.postDelayed({
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }, 300L)
            }
            return
        }

        if (hasPostActions && serverIsRunning) {
            cancelPendingPostActions()
            val settleMs = if (justStarted) currentPrefs.serverReadyDelayMs.coerceAtLeast(0L) else 0L
            if (settleMs > 0L) {
                emitLog("Waiting ${settleMs} ms for server to settle before running post-start actions (no port probe)...")
            }
            val runnable = Runnable {
                pendingPostActionRunnable = null
                PostActionHelper.runAfterToggle(
                    context = this,
                    prefs = currentPrefs,
                    onLog = { emitLog(it) },
                    onNoAppLaunched = {
                        if (currentPrefs.returnHome) {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                        }
                    }
                )
            }
            pendingPostActionRunnable = runnable
            handler.postDelayed(runnable, settleMs)
            return
        }

        if (currentPrefs.returnHome) {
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
        val currentPrefs = ensurePrefs()
        val candidates = listOf(currentPrefs.moreOptionsDesc, "More options", "More", "Options")
        for (label in candidates) {
            val match = findNodeByContentDesc(root, label, depth = 0)
            if (match != null) return match
        }
        // Fallback: check common AppCompat overflow view ID
        return try {
            val byId = root.findAccessibilityNodeInfosByViewId("android:id/overflow_menu_button")
            if (!byId.isNullOrEmpty()) byId.first() else null
        } catch (_: Exception) {
            null
        }
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, target: String): AccessibilityNodeInfo? {
        return try {
            val nodes = root.findAccessibilityNodeInfosByText(target)
            nodes.firstOrNull { node ->
                val t = node.text?.toString()?.trim() ?: return@firstOrNull false
                t.equals(target, ignoreCase = true) || t.contains(target, ignoreCase = true)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun findNodeByContentDesc(
        node: AccessibilityNodeInfo,
        target: String,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (depth > MAX_TREE_DEPTH) return null
        return try {
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty() &&
                (desc.equals(target, ignoreCase = true) || desc.contains(target, ignoreCase = true))
            ) {
                return node
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                val found = findNodeByContentDesc(child, target, depth + 1)
                if (found != null) return found
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return try {
            var current: AccessibilityNodeInfo? = node
            var depth = 0
            while (current != null && depth < 5) {
                if (current.isClickable) return current
                current = current.parent
                depth++
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "HeadUnitA11y"
        private const val AA_PACKAGE = "com.google.android.projection.gearhead"
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val VERIFY_WAIT_MS = 1200L
        private const val MAX_START_ATTEMPTS = 3
        private const val MAX_TREE_DEPTH = 40

        @Volatile
        var instance: HeadUnitAccessibilityService? = null
            private set

        private val logBuffer = ArrayDeque<String>(24)
        var onLogUpdated: ((List<String>) -> Unit)? = null
        var onConnectionChanged: ((Boolean) -> Unit)? = null

        private fun notifyConnectionChanged(connected: Boolean) {
            Handler(Looper.getMainLooper()).post {
                onConnectionChanged?.invoke(connected)
            }
        }

        fun isServiceEnabled(context: Context): Boolean {
            val expectedComponent = ComponentName(context, HeadUnitAccessibilityService::class.java)

            // Primary check: AccessibilityManager (handles Samsung One UI & Android 12-15 reliably)
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            if (am != null) {
                val list = try {
                    am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                } catch (_: Exception) {
                    emptyList()
                }
                if (list.any { info ->
                        val si = info.resolveInfo?.serviceInfo ?: return@any false
                        si.packageName == expectedComponent.packageName &&
                            si.name == expectedComponent.className
                    }
                ) {
                    return true
                }
            }

            // Fallback check: parse Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES safely
            val enabled = try {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            } catch (_: Exception) {
                null
            } ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next()) ?: continue
                if (component == expectedComponent) {
                    return true
                }
            }
            return false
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
