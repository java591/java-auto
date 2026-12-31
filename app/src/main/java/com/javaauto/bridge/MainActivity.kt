package com.javaauto.bridge

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import com.javaauto.bridge.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPrefs
    private val autoToggleHandler = Handler(Looper.getMainLooper())
    private var autoToggleFired = false
    private var firstActivityOptions: List<Pair<String, String>> = listOf("Default launcher activity" to "")
    private var secondActivityOptions: List<Pair<String, String>> = listOf("Default launcher activity" to "")

    private val autoRunModeOptions: List<Pair<String, AutomationCommand>> = listOf(
        "Smart Auto (start or restart)" to AutomationCommand.SMART_AUTO,
        "Ensure On only" to AutomationCommand.ENSURE_ON,
        "Cycle (stop then start)" to AutomationCommand.CYCLE
    )

    private val autoToggleRunnable = Runnable {
        if (prefs.autoRunToggle && HeadUnitAccessibilityService.instance != null) {
            runCommand(prefs.getAutoRunCommand())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = AppPrefs(this)

        applySystemBarInsets()
        bindAutomationSettings()
        bindMusicSettings()
        bindAppLauncherSettings()

        binding.btnOpenAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnDisableBatteryOpt.setOnClickListener {
            openBatteryOptimizationSettings()
        }

        binding.btnAppInfo.setOnClickListener {
            openAppInfoSettings()
        }

        binding.btnCycle.setOnClickListener {
            autoToggleHandler.removeCallbacks(autoToggleRunnable)
            runCommand(AutomationCommand.CYCLE)
        }
        binding.btnEnsureOn.setOnClickListener {
            autoToggleHandler.removeCallbacks(autoToggleRunnable)
            runCommand(AutomationCommand.ENSURE_ON)
        }
        binding.btnToggle.setOnClickListener {
            autoToggleHandler.removeCallbacks(autoToggleRunnable)
            runCommand(AutomationCommand.TOGGLE)
        }

        HeadUnitAccessibilityService.onLogUpdated = { lines ->
            renderLogs(lines)
        }
        HeadUnitAccessibilityService.onConnectionChanged = {
            refreshServiceStatus()
        }
        renderLogs(HeadUnitAccessibilityService.getLogs())
    }

    private fun applySystemBarInsets() {
        val baseLeft = binding.contentContainer.paddingLeft
        val baseTop = binding.contentContainer.paddingTop
        val baseRight = binding.contentContainer.paddingRight
        val baseBottom = binding.contentContainer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.contentContainer.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun bindAutomationSettings() {
        binding.switchReturnHome.isChecked = prefs.returnHome
        binding.switchReturnHome.setOnCheckedChangeListener { _, checked ->
            prefs.returnHome = checked
        }

        binding.cbAutoToggleOnLaunch.isChecked = prefs.autoRunToggle
        binding.cbAutoToggleOnLaunch.setOnCheckedChangeListener { _, checked ->
            prefs.autoRunToggle = checked
            if (!checked) {
                autoToggleHandler.removeCallbacks(autoToggleRunnable)
                refreshServiceStatus()
            } else if (!autoToggleFired) {
                scheduleAutoToggleIfReady()
            }
        }

        val modeLabels = autoRunModeOptions.map { it.first }
        binding.actvAutoRunMode.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, modeLabels)
        )
        val activeCmd = prefs.getAutoRunCommand()
        val matchedMode = autoRunModeOptions.firstOrNull { it.second == activeCmd }
            ?: autoRunModeOptions.first()
        binding.actvAutoRunMode.setText(matchedMode.first, false)
        binding.actvAutoRunMode.setOnItemClickListener { _, _, position, _ ->
            autoRunModeOptions.getOrNull(position)?.let { (_, cmd) ->
                prefs.autoRunModeName = cmd.name
            }
        }

        binding.etAutoRunDelaySec.setText(prefs.autoRunDelaySec.toString())
        binding.etAutoRunDelaySec.doAfterTextChanged { editable ->
            val parsed = editable?.toString()?.trim()?.toIntOrNull()
            if (parsed != null) {
                prefs.autoRunDelaySec = parsed
            }
        }

        binding.etServerReadyDelayMs.setText(prefs.serverReadyDelayMs.toString())
        binding.etServerReadyDelayMs.doAfterTextChanged { editable ->
            val parsed = editable?.toString()?.trim()?.toLongOrNull()
            if (parsed != null) {
                prefs.serverReadyDelayMs = parsed
            }
        }

        binding.cbShowToasts.isChecked = prefs.showStatusToasts
        binding.cbShowToasts.setOnCheckedChangeListener { _, checked ->
            prefs.showStatusToasts = checked
        }
    }

    private fun bindMusicSettings() {
        binding.cbAutoPlayMusic.isChecked = prefs.autoPlayMusic
        binding.cbAutoPlayMusic.setOnCheckedChangeListener { _, checked ->
            prefs.autoPlayMusic = checked
        }
        binding.cbMusicBackground.isChecked = prefs.musicPlayInBackground
        binding.cbMusicBackground.setOnCheckedChangeListener { _, checked ->
            prefs.musicPlayInBackground = checked
        }
        binding.cbMusicPlayPauseFallback.isChecked = prefs.musicUsePlayPauseFallback
        binding.cbMusicPlayPauseFallback.setOnCheckedChangeListener { _, checked ->
            prefs.musicUsePlayPauseFallback = checked
        }
        binding.etMusicPackage.setText(prefs.musicAppPackage)
        binding.etMusicPackage.doAfterTextChanged { editable ->
            prefs.musicAppPackage = editable?.toString()?.trim().orEmpty()
        }
        binding.etMusicPlayDelayMs.setText(prefs.musicPlayDelayMs.toString())
        binding.etMusicPlayDelayMs.doAfterTextChanged { editable ->
            val parsed = editable?.toString()?.trim()?.toLongOrNull()
            if (parsed != null) {
                prefs.musicPlayDelayMs = parsed
            }
        }
        binding.btnPickMusicApp.setOnClickListener {
            showMusicPlayerPicker()
        }
    }

    private fun bindAppLauncherSettings() {
        // 1st app launcher
        binding.cbOpenAppAfterToggle.isChecked = prefs.openAppAfterToggle
        binding.cbOpenAppAfterToggle.setOnCheckedChangeListener { _, checked ->
            prefs.openAppAfterToggle = checked
        }
        binding.etLaunchPackage.setText(prefs.launchAppPackage)
        binding.etLaunchPackage.doAfterTextChanged { editable ->
            val pkgName = editable?.toString()?.trim().orEmpty()
            if (pkgName != prefs.launchAppPackage) {
                prefs.launchAppPackage = pkgName
                prefs.launchAppActivity = ""
                refreshActivityDropdown(
                    pkgName = pkgName,
                    preserveSelection = false,
                    isSecondApp = false,
                    dropdown = binding.actvLaunchActivity,
                    layout = binding.tilLaunchActivity
                )
            }
        }
        binding.etLaunchAppDelayMs.setText(prefs.launchAppDelayMs.toString())
        binding.etLaunchAppDelayMs.doAfterTextChanged { editable ->
            val parsed = editable?.toString()?.trim()?.toLongOrNull()
            if (parsed != null) {
                prefs.launchAppDelayMs = parsed
            }
        }
        binding.btnPickLaunchApp.setOnClickListener {
            showAppPickerDialog(isSecondApp = false)
        }
        binding.actvLaunchActivity.setOnItemClickListener { _, _, position, _ ->
            prefs.launchAppActivity = firstActivityOptions.getOrNull(position)?.second.orEmpty()
        }
        refreshActivityDropdown(
            pkgName = prefs.launchAppPackage,
            preserveSelection = true,
            isSecondApp = false,
            dropdown = binding.actvLaunchActivity,
            layout = binding.tilLaunchActivity
        )

        // 2nd app launcher
        binding.cbOpenSecondAppAfterToggle.isChecked = prefs.openSecondAppAfterToggle
        binding.cbOpenSecondAppAfterToggle.setOnCheckedChangeListener { _, checked ->
            prefs.openSecondAppAfterToggle = checked
        }
        binding.etSecondLaunchPackage.setText(prefs.secondLaunchAppPackage)
        binding.etSecondLaunchPackage.doAfterTextChanged { editable ->
            val pkgName = editable?.toString()?.trim().orEmpty()
            if (pkgName != prefs.secondLaunchAppPackage) {
                prefs.secondLaunchAppPackage = pkgName
                prefs.secondLaunchAppActivity = ""
                refreshActivityDropdown(
                    pkgName = pkgName,
                    preserveSelection = false,
                    isSecondApp = true,
                    dropdown = binding.actvSecondLaunchActivity,
                    layout = binding.tilSecondLaunchActivity
                )
            }
        }
        binding.etSecondLaunchAppDelayMs.setText(prefs.secondLaunchAppDelayMs.toString())
        binding.etSecondLaunchAppDelayMs.doAfterTextChanged { editable ->
            val parsed = editable?.toString()?.trim()?.toLongOrNull()
            if (parsed != null) {
                prefs.secondLaunchAppDelayMs = parsed
            }
        }
        binding.btnPickSecondLaunchApp.setOnClickListener {
            showAppPickerDialog(isSecondApp = true)
        }
        binding.actvSecondLaunchActivity.setOnItemClickListener { _, _, position, _ ->
            prefs.secondLaunchAppActivity = secondActivityOptions.getOrNull(position)?.second.orEmpty()
        }
        refreshActivityDropdown(
            pkgName = prefs.secondLaunchAppPackage,
            preserveSelection = true,
            isSecondApp = true,
            dropdown = binding.actvSecondLaunchActivity,
            layout = binding.tilSecondLaunchActivity
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        autoToggleFired = false
    }

    override fun onResume() {
        super.onResume()
        refreshServiceStatus()
        scheduleAutoToggleIfReady()
    }

    override fun onPause() {
        autoToggleHandler.removeCallbacks(autoToggleRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        autoToggleHandler.removeCallbacksAndMessages(null)
        HeadUnitAccessibilityService.onLogUpdated = null
        HeadUnitAccessibilityService.onConnectionChanged = null
        super.onDestroy()
    }

    private fun scheduleAutoToggleIfReady() {
        if (!prefs.autoRunToggle || autoToggleFired) return
        if (HeadUnitAccessibilityService.instance == null) return

        autoToggleFired = true
        val delaySec = prefs.autoRunDelaySec
        val delayMs = delaySec * 1000L
        val modeLabel = prefs.getAutoRunCommand().displayName
        binding.tvServiceHint.text = "Running $modeLabel in ${delaySec}s..."
        autoToggleHandler.removeCallbacks(autoToggleRunnable)
        autoToggleHandler.postDelayed(autoToggleRunnable, delayMs)
    }

    private fun runCommand(command: AutomationCommand) {
        val service = HeadUnitAccessibilityService.instance
        if (service == null) {
            val enabledInSettings = HeadUnitAccessibilityService.isServiceEnabled(this)
            val msg = if (enabledInSettings) {
                "Service enabled but stopped — toggle it Off/On and set Battery to Unrestricted"
            } else {
                "Enable Accessibility Service first"
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        service.trigger(command)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings() {
        if (isIgnoringBatteryOptimizations()) {
            openAppInfoSettings()
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
            return
        } catch (_: Exception) {
            // Fall through to general list / app info
        }
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            openAppInfoSettings()
        }
    }

    private fun openAppInfoSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
        } catch (_: Exception) {
            Toast.makeText(this, "Open Settings → Apps → Java Auto", Toast.LENGTH_SHORT).show()
        }
    }

    private fun queryInstalledApps(): List<Pair<String, String>> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(launcherIntent, 0)
        }

        return resolveInfos
            .mapNotNull { info ->
                val pkgName = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkgName == packageName) return@mapNotNull null
                val label = info.loadLabel(packageManager)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { pkgName }
                label to pkgName
            }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }

    private fun queryMusicPackages(): Set<String> {
        val musicIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                musicIntent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(musicIntent, 0)
        }
        return resolveInfos.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun isLikelyMusicApp(label: String, pkgName: String, musicPackages: Set<String>): Boolean {
        if (pkgName in musicPackages) return true
        val combined = "$label $pkgName".lowercase()
        val keywords = listOf(
            "music", "spotify", "poweramp", "audible", "podcast", "tidal",
            "deezer", "pandora", "soundcloud", "bandcamp", "qobuz", "plexamp",
            "symfonium", "musicolet", "vlc", "foobar", "aimp", "tunein",
            "iheart", "radio", "audio", "media"
        )
        return keywords.any { combined.contains(it) }
    }

    private fun showMusicPlayerPicker() {
        val allApps = queryInstalledApps()
        val musicPackages = queryMusicPackages()
        val (musicApps, otherApps) = allApps.partition { (label, pkgName) ->
            isLikelyMusicApp(label, pkgName, musicPackages)
        }

        val options = buildList {
            add("Any active player" to "")
            addAll(musicApps)
            addAll(otherApps)
        }

        val items = options.map { (label, pkgName) ->
            if (pkgName.isEmpty()) {
                "$label\n(Sends play command to active media session)"
            } else {
                val tag = if (pkgName in musicPackages || musicApps.any { it.second == pkgName }) " [Music]" else ""
                "$label$tag\n$pkgName"
            }
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle("Choose music player")
            .setItems(items) { _, index ->
                val selectedPkg = options[index].second
                binding.etMusicPackage.setText(selectedPkg)
                prefs.musicAppPackage = selectedPkg
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAppPickerDialog(isSecondApp: Boolean) {
        val apps = queryInstalledApps()
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show()
            return
        }

        val title = if (isSecondApp) "Choose 2nd app to launch" else "Choose 1st app to launch"
        val items = apps.map { (label, pkgName) -> "$label\n$pkgName" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(items) { _, index ->
                val selectedPkg = apps[index].second
                if (isSecondApp) {
                    prefs.secondLaunchAppPackage = selectedPkg
                    prefs.secondLaunchAppActivity = ""
                    binding.etSecondLaunchPackage.setText(selectedPkg)
                    refreshActivityDropdown(
                        pkgName = selectedPkg,
                        preserveSelection = false,
                        isSecondApp = true,
                        dropdown = binding.actvSecondLaunchActivity,
                        layout = binding.tilSecondLaunchActivity
                    )
                } else {
                    prefs.launchAppPackage = selectedPkg
                    prefs.launchAppActivity = ""
                    binding.etLaunchPackage.setText(selectedPkg)
                    refreshActivityDropdown(
                        pkgName = selectedPkg,
                        preserveSelection = false,
                        isSecondApp = false,
                        dropdown = binding.actvLaunchActivity,
                        layout = binding.tilLaunchActivity
                    )
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshActivityDropdown(
        pkgName: String,
        preserveSelection: Boolean,
        isSecondApp: Boolean,
        dropdown: MaterialAutoCompleteTextView,
        layout: TextInputLayout
    ) {
        val discovered = if (pkgName.isNotBlank()) loadExportedActivities(pkgName) else emptyList()
        val options = buildList {
            add("Default launcher activity" to "")
            addAll(discovered)
        }

        if (isSecondApp) {
            secondActivityOptions = options
        } else {
            firstActivityOptions = options
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, options.map { it.first })
        dropdown.setAdapter(adapter)

        val currentSaved = if (isSecondApp) prefs.secondLaunchAppActivity else prefs.launchAppActivity
        val desiredActivity = if (preserveSelection) currentSaved else ""
        val match = options.firstOrNull { it.second == desiredActivity }
        if (match != null) {
            dropdown.setText(match.first, false)
        } else {
            if (isSecondApp) {
                prefs.secondLaunchAppActivity = ""
            } else {
                prefs.launchAppActivity = ""
            }
            dropdown.setText(options.first().first, false)
        }

        layout.helperText = when {
            pkgName.isBlank() -> "Choose an app first to list its activities."
            discovered.isEmpty() -> "No exported activities found — will use default launcher."
            else -> "${discovered.size} exported activities available"
        }
    }

    private fun loadExportedActivities(pkgName: String): List<Pair<String, String>> {
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    pkgName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkgName, PackageManager.GET_ACTIVITIES)
            }

            pkgInfo.activities
                .orEmpty()
                .filter { it.exported && it.enabled && it.name.isNotBlank() }
                .distinctBy { it.name }
                .map { info ->
                    val shortName = if (info.name.startsWith(pkgName)) {
                        info.name.removePrefix(pkgName)
                    } else {
                        info.name.substringAfterLast('.')
                    }
                    val label = try {
                        info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val display = if (label.isNotEmpty() && !label.equals(shortName, ignoreCase = true)) {
                        "$shortName — $label"
                    } else {
                        shortName
                    }
                    display to info.name
                }
                .sortedBy { it.first.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun refreshServiceStatus() {
        val enabled = HeadUnitAccessibilityService.isServiceEnabled(this)
        val connected = HeadUnitAccessibilityService.instance != null
        val unrestricted = isIgnoringBatteryOptimizations()

        when {
            enabled && connected -> {
                binding.tvServiceStatus.text = "Accessibility Service: Enabled & Connected"
                binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
                binding.tvServiceHint.text = if (prefs.autoRunToggle && !autoToggleFired) {
                    "Auto-run ready (${prefs.getAutoRunCommand().displayName} in ${prefs.autoRunDelaySec}s)..."
                } else {
                    "Connected and ready to automate Android Auto Head Unit Server."
                }
            }
            enabled && !connected -> {
                binding.tvServiceStatus.text = "Accessibility Service: Enabled (Not Running)"
                binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
                binding.tvServiceHint.text =
                    "Android stopped or disconnected the service (common with Battery Optimization or after reinstalling). Set Battery to Unrestricted, then toggle the service Off and back On."
            }
            else -> {
                binding.tvServiceStatus.text = "Accessibility Service: Disabled"
                binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
                binding.tvServiceHint.text =
                    "Enable this service in Accessibility Settings. If blocked or turned off after sideloading, tap App Info → ⋮ → Allow restricted settings first."
            }
        }

        if (unrestricted) {
            binding.btnDisableBatteryOpt.text = "Battery: Unrestricted"
            binding.btnDisableBatteryOpt.setTextColor(ContextCompat.getColor(this, R.color.accent_blue_soft))
            binding.btnDisableBatteryOpt.strokeColor =
                ContextCompat.getColorStateList(this, R.color.accent_blue_border)
        } else {
            binding.btnDisableBatteryOpt.text = "Unrestricted Battery"
            binding.btnDisableBatteryOpt.setTextColor(ContextCompat.getColor(this, R.color.brand_primary_light))
            binding.btnDisableBatteryOpt.strokeColor =
                ContextCompat.getColorStateList(this, R.color.brand_primary)
        }
    }

    private fun renderLogs(lines: List<String>) {
        binding.tvLog.text = if (lines.isEmpty()) {
            "Ready. Tap an action above to run."
        } else {
            lines.joinToString("\n")
        }
    }
}
