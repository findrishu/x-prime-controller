package com.pocketpad.controller

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity(), UdpControllerClient.Listener {

    private enum class Mode { GAMEPAD, FIGHT, RACING, FLY, KBM, ACTION, PSP }

    private companion object {
        const val DEFAULT_HAPTICS = true
        const val DEFAULT_HAPTIC_INTENSITY = 1.0f
        const val DEFAULT_RUMBLE = true
        const val DEFAULT_DEADZONE = 0.08f
        const val DEFAULT_RS_SENS = 0.55f
        const val DEFAULT_GYRO_SENS = 1.35f
        const val DEFAULT_MOUSE_SENS = 1.6f
        const val DEFAULT_CONTROL_SCALE = 1.0f
        const val DEFAULT_ICON_SCALE = 1.0f
        const val DEFAULT_KBM_SWAP = false
        const val DEFAULT_PAD_KBM = false
        const val DEFAULT_TILT_RANGE = 25.0f
        const val DEFAULT_TILT_DZ = 3.0f
        const val DEFAULT_TILT_SMOOTH = 0.35f
        const val DEFAULT_TILT_INV_P = false
        const val DEFAULT_TILT_INV_R = false
        const val ENABLE_STARTUP_SOUND = true
    }

    private class NavIconView(
        context: Context,
        private val iconName: String,
        var tintColor: Int
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = minOf(width, height).toFloat()
            Ui3D.drawIcon(canvas, iconName, width * 0.5f, height * 0.5f, s * 0.90f, tintColor, paint)
        }
        fun setTint(color: Int) {
            tintColor = color
            invalidate()
        }
    }

    private data class SegmentTab(
        val mode: Mode,
        val box: LinearLayout,
        val icon: NavIconView,
        val label: TextView
    )

    private lateinit var client: UdpControllerClient
    private lateinit var gamepadView: GamepadView
    private lateinit var fighterView: FighterView
    private lateinit var racingView: RacingView
    private lateinit var flightView: FlightView
    private lateinit var kbmView: TouchpadKeyboardView
    private lateinit var actionView: ActionView
    private lateinit var pspView: PspView

    private lateinit var statusDot: View
    private lateinit var wifiSwitch: UiverseWifiSwitch
    private lateinit var connectText: TextView
    private val segmentTabs = ArrayList<SegmentTab>()

    private var currentMode = Mode.GAMEPAD
    private var discoveredPcs: List<Protocol.DiscoveredPc> = emptyList()
    private var discoveryListContainer: LinearLayout? = null
    private var discoveryDialog: AlertDialog? = null

    private var rumbleEnabled = DEFAULT_RUMBLE
    private var hapticsEnabled = DEFAULT_HAPTICS
    private var hapticIntensity = DEFAULT_HAPTIC_INTENSITY
    private var stickDeadzone = DEFAULT_DEADZONE
    private var rightStickSensitivity = DEFAULT_RS_SENS
    private var gyroSensitivity = DEFAULT_GYRO_SENS
    private var mouseSensitivity = DEFAULT_MOUSE_SENS
    private var controlScale = DEFAULT_CONTROL_SCALE
    private var iconScale = DEFAULT_ICON_SCALE
    private var kbmSwapSides = DEFAULT_KBM_SWAP
    private var padKbmMirror = DEFAULT_PAD_KBM
    private var preferredPlayerSlot = -1 // -1 = Auto, 0..3 = P1..P4
    private var clientId: String = ""
    private var tiltConfig = FlightView.TiltConfig()
    private var didAutoCalOnConnect = false
    private var liveDebugText: TextView? = null
    private var lastConnectHintMs = 0L
    private var startupPlayer: MediaPlayer? = null

    private val prefs by lazy { getSharedPreferences("pocketpad_prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        loadPreferences()
        buildLayout()
        if (savedInstanceState == null && ENABLE_STARTUP_SOUND) {
            playStartupSoundSafe()
        }

        client = UdpControllerClient(this)
        client.clientId = clientId
        client.preferredSlot = preferredPlayerSlot
        client.start()
        client.discoverOnLan()

        // Prefer USB Direct (adb reverse tcp:55556) if plugged in; otherwise fall back to last Wi-Fi IP
        client.tryConnectUsb { ok ->
            if (!ok) {
                val lastIp = prefs.getString("last_ip", null)
                val lastPort = prefs.getInt("last_port", Protocol.DEFAULT_PORT)
                if (!lastIp.isNullOrBlank()) {
                    client.connectUdp(lastIp, lastPort)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        when (currentMode) {
            Mode.RACING -> racingView.startSensors()
            Mode.FLY -> flightView.startSensors()
            Mode.KBM -> kbmView.startSensors()
            else -> Unit
        }
    }

    override fun onPause() {
        super.onPause()
        racingView.stopSensors()
        flightView.stopSensors()
        kbmView.stopSensors()
        gamepadView.resetAllTouches()
        fighterView.resetAllTouches()
        racingView.resetAllTouches()
        flightView.resetAllTouches()
        kbmView.resetAllTouches()
        actionView.resetAllTouches()
        pspView.resetAllTouches()
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseStartupPlayer()
        client.stop()
    }

    private fun playStartupSoundSafe() {
        try {
            releaseStartupPlayer()
            val mp = MediaPlayer.create(
                applicationContext,
                R.raw.core_ready,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
                0
            ) ?: return
            startupPlayer = mp
            mp.setVolume(0.85f, 0.85f)
            mp.setOnCompletionListener { releaseStartupPlayer() }
            mp.setOnErrorListener { _, _, _ ->
                releaseStartupPlayer()
                true
            }
            Haptics.startupPowerUp(this, hapticsEnabled)
            mp.start()
        } catch (_: Throwable) {
            releaseStartupPlayer()
        }
    }

    private fun releaseStartupPlayer() {
        try {
            startupPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        } catch (_: Throwable) {
        } finally {
            startupPlayer = null
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun loadPreferences() {
        hapticsEnabled = prefs.getBoolean("haptics", DEFAULT_HAPTICS)
        hapticIntensity = prefs.getFloat("haptic_intensity", DEFAULT_HAPTIC_INTENSITY).coerceIn(0f, 1f)
        Haptics.intensityScale = hapticIntensity
        rumbleEnabled = prefs.getBoolean("rumble", DEFAULT_RUMBLE)
        stickDeadzone = prefs.getFloat("deadzone", DEFAULT_DEADZONE)
        rightStickSensitivity = prefs.getFloat("rs_sens", DEFAULT_RS_SENS).coerceIn(0.20f, 1.50f)
        gyroSensitivity = prefs.getFloat("gyro_sens", DEFAULT_GYRO_SENS)
        mouseSensitivity = prefs.getFloat("mouse_sens", DEFAULT_MOUSE_SENS)
        controlScale = prefs.getFloat("control_scale", DEFAULT_CONTROL_SCALE).coerceIn(0.75f, 1.22f)
        iconScale = prefs.getFloat("icon_scale", DEFAULT_ICON_SCALE).coerceIn(0.65f, 1.35f)
        kbmSwapSides = prefs.getBoolean("kbm_swap", DEFAULT_KBM_SWAP)
        padKbmMirror = prefs.getBoolean("pad_kbm", DEFAULT_PAD_KBM)
        preferredPlayerSlot = prefs.getInt("preferred_slot", -1)
        clientId = prefs.getString("client_id", null) ?: run {
            val id = "vp-${java.util.UUID.randomUUID().toString().take(8)}"
            prefs.edit().putString("client_id", id).apply()
            id
        }
        tiltConfig = FlightView.TiltConfig(
            rangeDeg = prefs.getFloat("tilt_range", DEFAULT_TILT_RANGE),
            deadzoneDeg = prefs.getFloat("tilt_dz", DEFAULT_TILT_DZ),
            smoothingAlpha = prefs.getFloat("tilt_smooth", DEFAULT_TILT_SMOOTH),
            invertPitch = prefs.getBoolean("tilt_inv_p", DEFAULT_TILT_INV_P),
            invertRoll = prefs.getBoolean("tilt_inv_r", DEFAULT_TILT_INV_R)
        )
    }

    private fun savePreferences() {
        prefs.edit()
            .putBoolean("haptics", hapticsEnabled)
            .putFloat("haptic_intensity", hapticIntensity)
            .putBoolean("rumble", rumbleEnabled)
            .putFloat("deadzone", stickDeadzone)
            .putFloat("rs_sens", rightStickSensitivity)
            .putFloat("gyro_sens", gyroSensitivity)
            .putFloat("mouse_sens", mouseSensitivity)
            .putFloat("control_scale", controlScale)
            .putFloat("icon_scale", iconScale)
            .putBoolean("kbm_swap", kbmSwapSides)
            .putBoolean("pad_kbm", padKbmMirror)
            .putInt("preferred_slot", preferredPlayerSlot)
            .putFloat("tilt_range", tiltConfig.rangeDeg)
            .putFloat("tilt_dz", tiltConfig.deadzoneDeg)
            .putFloat("tilt_smooth", tiltConfig.smoothingAlpha)
            .putBoolean("tilt_inv_p", tiltConfig.invertPitch)
            .putBoolean("tilt_inv_r", tiltConfig.invertRoll)
            .apply()
    }

    private fun applySettingsToViews() {
        Haptics.intensityScale = hapticIntensity
        gamepadView.hapticsEnabled = hapticsEnabled
        gamepadView.stickDeadzone = stickDeadzone
        gamepadView.rightStickSensitivity = rightStickSensitivity
        gamepadView.controlScale = controlScale
        gamepadView.iconScale = iconScale
        gamepadView.refreshLayout()

        fighterView.hapticsEnabled = hapticsEnabled
        fighterView.controlScale = controlScale
        fighterView.iconScale = iconScale
        fighterView.refreshLayout()

        racingView.hapticsEnabled = hapticsEnabled
        racingView.gyroSensitivity = gyroSensitivity
        racingView.controlScale = controlScale
        racingView.iconScale = iconScale
        racingView.refreshLayout()

        flightView.hapticsEnabled = hapticsEnabled
        flightView.tiltConfig = tiltConfig
        flightView.controlScale = controlScale
        flightView.iconScale = iconScale
        flightView.refreshLayout()

        kbmView.hapticsEnabled = hapticsEnabled
        kbmView.mouseSensitivity = mouseSensitivity
        kbmView.gyroCameraSensitivity = gyroSensitivity
        kbmView.iconScale = iconScale
        kbmView.controlScale = controlScale
        kbmView.swapSides = kbmSwapSides
        kbmView.refreshLayout()

        actionView.hapticsEnabled = hapticsEnabled
        actionView.mouseSensitivity = mouseSensitivity
        actionView.controlScale = controlScale
        actionView.iconScale = iconScale
        actionView.refreshLayout()

        pspView.hapticsEnabled = hapticsEnabled
        pspView.stickDeadzone = stickDeadzone
        pspView.rightStickSensitivity = rightStickSensitivity
        pspView.controlScale = controlScale
        pspView.iconScale = iconScale
        pspView.refreshLayout()
        if (::client.isInitialized) {
            client.preferredSlot = preferredPlayerSlot
            if (client.isConnected) {
                client.sendPadKbmMirror(padKbmMirror)
            }
        }
    }

    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // Minimal Pure-Black Top Bar (FrameLayout keeps mode switcher mathematically dead-center!)
        val hudBar = FrameLayout(this).apply {
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setBackgroundColor(Color.BLACK)
        }

        val leftGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Tactile Uiverse.io metallic Wi-Fi connection switch + unified status pill
        // Protected against mis-clicks: while connected, hold 0.5s to open Connect dialog.
        fun showHoldHint() {
            val now = System.currentTimeMillis()
            if (now - lastConnectHintMs > 3000L) {
                lastConnectHintMs = now
                Toast.makeText(this, "Hold connection icon to change PC", Toast.LENGTH_SHORT).show()
            }
        }
        wifiSwitch = UiverseWifiSwitch(this).apply {
            contentDescription = "Wi-Fi connection switch"
            onToggleRequested = {
                Haptics.heavy(this@MainActivity, hapticsEnabled)
                showConnectDialog()
            }
            onLockedTapHint = { showHoldHint() }
        }
        leftGroup.addView(wifiSwitch, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(7) })

        // Cohesive OLED Glass Connection Status Pill (long-press when connected)
        val connectPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(7), dp(13), dp(7))
            background = pillDrawable("#0E0E14", "#2E2E3B", dp(19).toFloat())
            setOnClickListener {
                if (client.isConnected) showHoldHint() else showConnectDialog()
            }
            setOnLongClickListener {
                Haptics.heavy(this@MainActivity, hapticsEnabled)
                showConnectDialog()
                true
            }
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F59E0B"))
            }
        }
        connectPill.addView(statusDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(6) })
        connectText = TextView(this).apply {
            text = "Connect"
            textSize = 10.5f
            letterSpacing = 0.03f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#E5E5E5"))
        }
        connectPill.addView(connectText)
        leftGroup.addView(connectPill)
        hudBar.addView(leftGroup, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.START or Gravity.CENTER_VERTICAL
        ))

        // 7-Mode Segmented Switcher — centered strictly on screen
        val segmentBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = pillDrawable("#0E0E11", "#222228", dp(20).toFloat())
        }
        segmentTabs.clear()
        segmentTabs.add(makeSegmentTab(Mode.GAMEPAD, "gamepad", "PAD", true))
        segmentTabs.add(makeSegmentTab(Mode.FIGHT, "fight", "FIGHT", false))
        segmentTabs.add(makeSegmentTab(Mode.RACING, "racing", "RACE", false))
        segmentTabs.add(makeSegmentTab(Mode.FLY, "plane", "FLY", false))
        segmentTabs.add(makeSegmentTab(Mode.KBM, "kbm", "KBM", false))
        segmentTabs.add(makeSegmentTab(Mode.ACTION, "target", "ACT", false))
        segmentTabs.add(makeSegmentTab(Mode.PSP, "psp", "PSP", false))
        for (tab in segmentTabs) segmentBox.addView(tab.box)
        hudBar.addView(segmentBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))

        // Settings Icon Pill
        val settingsBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = pillDrawable("#111114", "#28282E", dp(18).toFloat())
            setOnClickListener { showSettingsDialog() }
        }
        settingsBtn.addView(
            NavIconView(this, "settings", Color.parseColor("#D4D4D8")),
            LinearLayout.LayoutParams(dp(14), dp(14))
        )
        hudBar.addView(settingsBtn, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.CENTER_VERTICAL
        ))

        root.addView(hudBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Subtle 1dp Hairline Divider
        root.addView(
            View(this).apply { setBackgroundColor(Color.parseColor("#18181C")) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        )

        // Controller Views Container
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        gamepadView = GamepadView(this).apply {
            onStateChanged = { state -> if (currentMode == Mode.GAMEPAD) client.updateGamepadState(state) }
        }
        fighterView = FighterView(this).apply {
            visibility = View.GONE
            onStateChanged = { state -> if (currentMode == Mode.FIGHT) client.updateGamepadState(state) }
            onKeyEvent = { key, down -> if (currentMode == Mode.FIGHT) client.sendKey(key, down) }
        }
        racingView = RacingView(this).apply {
            visibility = View.GONE
            onStateChanged = { state -> if (currentMode == Mode.RACING) client.updateGamepadState(state) }
        }
        flightView = FlightView(this).apply {
            visibility = View.GONE
            wtMode = prefs.getBoolean("fly_wt_mode", true)
            onWtModeChanged = { enabled ->
                prefs.edit().putBoolean("fly_wt_mode", enabled).apply()
                Toast.makeText(
                    this@MainActivity,
                    if (enabled) "FLY: Pure Xbox (WT XBOX — no KB/mouse clash)" else "FLY: Viper / Sim (RT=Throttle)",
                    Toast.LENGTH_SHORT
                ).show()
            }
            onStateChanged = { state -> if (currentMode == Mode.FLY) client.updateGamepadState(state) }
            onKeyEvent = { key, down -> if (currentMode == Mode.FLY) client.sendKey(key, down) }
            onAimDrag = { dx, dy -> if (currentMode == Mode.FLY) client.sendMouseMove(dx, dy) }
            onThrottleScroll = { dy -> if (currentMode == Mode.FLY) client.sendMouseScroll(dy) }
            onRequestDebugDialog = { showTiltDebugDialog() }
            onTelemetryUpdated = { t -> updateLiveDebugText(t) }
        }
        kbmView = TouchpadKeyboardView(this).apply {
            visibility = View.GONE
            onRequestProfileDialog = { showKbmProfileDialog() }
            actionListener = object : TouchpadKeyboardView.ActionListener {
                override fun onMouseMove(dx: Float, dy: Float) = client.sendMouseMove(dx, dy)
                override fun onMouseButton(btn: String, down: Boolean) = client.sendMouseButton(btn, down)
                override fun onMouseScroll(dy: Float) = client.sendMouseScroll(dy)
                override fun onKey(key: String, down: Boolean) = client.sendKey(key, down)
                override fun onRequestTypeText() = showTypeTextDialog()
            }
        }
        actionView = ActionView(this).apply {
            visibility = View.GONE
            actionListener = object : ActionView.ActionListener {
                override fun onMouseMove(dx: Float, dy: Float) = client.sendMouseMove(dx, dy)
                override fun onMouseButton(btn: String, down: Boolean) = client.sendMouseButton(btn, down)
                override fun onMouseScroll(dy: Float) = client.sendMouseScroll(dy)
                override fun onKey(key: String, down: Boolean) = client.sendKey(key, down)
                override fun onRequestTypeText() = showTypeTextDialog()
            }
        }
        pspView = PspView(this).apply {
            visibility = View.GONE
            onStateChanged = { state -> if (currentMode == Mode.PSP) client.updateGamepadState(state) }
            onKeyEvent = { key, down -> if (currentMode == Mode.PSP) client.sendKey(key, down) }
        }

        val fullParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        container.addView(gamepadView, fullParams)
        container.addView(fighterView, fullParams)
        container.addView(racingView, fullParams)
        container.addView(flightView, fullParams)
        container.addView(kbmView, fullParams)
        container.addView(actionView, fullParams)
        container.addView(pspView, fullParams)

        root.addView(container, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applySettingsToViews()
    }

    private fun makeSegmentTab(mode: Mode, iconName: String, text: String, active: Boolean): SegmentTab {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(8), dp(5))
            setOnClickListener { switchMode(mode) }
        }
        val icon = NavIconView(this, iconName, if (active) Color.BLACK else Color.parseColor("#8A8A93"))
        val label = TextView(this).apply {
            this.text = text
            textSize = 9.0f
            letterSpacing = 0.06f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        box.addView(icon, LinearLayout.LayoutParams(dp(13), dp(13)).apply { rightMargin = dp(4) })
        box.addView(label)
        val tab = SegmentTab(mode, box, icon, label)
        styleSegmentTab(tab, active)
        return tab
    }

    private fun styleSegmentTab(tab: SegmentTab, active: Boolean) {
        val fg = if (active) Color.BLACK else Color.parseColor("#8A8A93")
        tab.icon.setTint(fg)
        tab.label.setTextColor(fg)
        tab.box.background = if (active) {
            GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.WHITE)
            }
        } else null
    }

    private fun switchMode(mode: Mode) {
        if (currentMode == mode) return
        Haptics.stopLoop(this)
        Haptics.click(this, hapticsEnabled)
        gamepadView.resetAllTouches()
        fighterView.resetAllTouches()
        racingView.resetAllTouches()
        flightView.resetAllTouches()
        kbmView.resetAllTouches()
        actionView.resetAllTouches()
        pspView.resetAllTouches()
        racingView.stopSensors()
        flightView.stopSensors()
        kbmView.stopSensors()
        client.updateGamepadState(Protocol.GamepadState())

        currentMode = mode
        gamepadView.visibility = if (mode == Mode.GAMEPAD) View.VISIBLE else View.GONE
        fighterView.visibility = if (mode == Mode.FIGHT) View.VISIBLE else View.GONE
        racingView.visibility = if (mode == Mode.RACING) View.VISIBLE else View.GONE
        flightView.visibility = if (mode == Mode.FLY) View.VISIBLE else View.GONE
        kbmView.visibility = if (mode == Mode.KBM) View.VISIBLE else View.GONE
        actionView.visibility = if (mode == Mode.ACTION) View.VISIBLE else View.GONE
        pspView.visibility = if (mode == Mode.PSP) View.VISIBLE else View.GONE

        when (mode) {
            Mode.RACING -> racingView.startSensors()
            Mode.FLY -> flightView.startSensors()
            Mode.KBM -> kbmView.startSensors()
            else -> Unit
        }

        for (tab in segmentTabs) styleSegmentTab(tab, tab.mode == mode)
    }

    private fun pillDrawable(fillHex: String, strokeHex: String, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    @Suppress("DEPRECATION")
    private fun darkDialogBuilder(): AlertDialog.Builder {
        return AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
    }

    private fun showConnectDialog() {
        client.discoverOnLan()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        // USB Direct 1-tap button (bypasses Wi-Fi & Windows Firewall completely)
        val usbBtn = Button(this).apply {
            text = "⚡ Connect via USB Cable (Fastest • No Firewall)"
            isAllCaps = false
            setTextColor(Color.BLACK)
            background = pillDrawable("#4ADE80", "#4ADE80", dp(10).toFloat())
            setOnClickListener {
                client.tryConnectUsb { ok ->
                    if (ok) {
                        discoveryDialog?.dismiss()
                    } else {
                        text = "USB tunnel not ready — check PC server"
                    }
                }
            }
        }
        layout.addView(usbBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        layout.addView(TextView(this).apply {
            text = "Available PCs on your Wi-Fi"
            textSize = 12.5f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, 0, 0, dp(8))
        })

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        discoveryListContainer = listBox
        layout.addView(listBox)
        refreshDiscoveryListUi()

        layout.addView(TextView(this).apply {
            text = "Manual IP & Port"
            textSize = 12.5f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, dp(14), 0, dp(4))
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val ipInput = EditText(this).apply {
            hint = "192.168.1.10"
            setText(prefs.getString("last_ip", "") ?: "")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#52525B"))
            inputType = InputType.TYPE_CLASS_TEXT
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val portInput = EditText(this).apply {
            hint = "Port"
            setText(prefs.getInt("last_port", Protocol.DEFAULT_PORT).toString())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#52525B"))
            inputType = InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(dp(80), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        row.addView(ipInput)
        row.addView(portInput)
        layout.addView(row)

        val dialog = darkDialogBuilder()
            .setTitle("X-PRIME • Connect PC")
            .setView(layout)
            .setPositiveButton("Connect") { _, _ ->
                val ip = ipInput.text.toString().trim()
                val port = portInput.text.toString().toIntOrNull() ?: Protocol.DEFAULT_PORT
                if (ip.isNotEmpty()) connectAndSave(ip, port, ip)
            }
            .setNeutralButton("Rescan", null)
            .setNegativeButton("Disconnect") { _, _ -> client.disconnect() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { client.discoverOnLan() }
        }
        dialog.setOnDismissListener {
            discoveryListContainer = null
            discoveryDialog = null
        }
        discoveryDialog = dialog
        dialog.show()
    }

    private fun refreshDiscoveryListUi() {
        val box = discoveryListContainer ?: return
        box.removeAllViews()
        if (discoveredPcs.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Scanning Wi-Fi..."
                textSize = 12f
                setTextColor(Color.parseColor("#737373"))
            })
            return
        }
        for (pc in discoveredPcs) {
            val modeTag = if (pc.xboxReady) "Xbox + KBM" else "KBM"
            val btn = Button(this).apply {
                text = "${pc.name}  •  ${pc.ip}  •  ${pc.rttMs}ms  •  $modeTag"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = pillDrawable("#18181B", "#2E2E35", dp(10).toFloat())
                setOnClickListener {
                    connectAndSave(pc.ip, pc.port, pc.name)
                    discoveryDialog?.dismiss()
                }
            }
            box.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) })
        }
    }

    private fun connectAndSave(ip: String, port: Int, name: String) {
        prefs.edit().putString("last_ip", ip).putInt("last_port", port).apply()
        client.connectUdp(ip, port, name)
    }

    private fun showSettingsDialog() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#070709"))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }
        scroll.addView(layout)

        fun addSectionCard(title: String, accentHex: String): LinearLayout {
            val heading = TextView(this).apply {
                text = title
                textSize = 10f
                letterSpacing = 0.14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.parseColor(accentHex))
                setPadding(dp(4), dp(6), 0, dp(5))
            }
            layout.addView(heading)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(12))
                background = pillDrawable("#101015", "#24242E", dp(14).toFloat())
            }
            layout.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
            return card
        }

        fun makeSwitchRow(card: LinearLayout, title: String, subtitle: String, checked: Boolean, addDivider: Boolean): Switch {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(10)
                }
            }
            textCol.addView(TextView(this).apply {
                text = title
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
            })
            textCol.addView(TextView(this).apply {
                text = subtitle
                textSize = 10.5f
                setTextColor(Color.parseColor("#8A8A93"))
            })
            @Suppress("DEPRECATION")
            val sw = Switch(this).apply {
                isChecked = checked
            }
            row.addView(textCol)
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            card.addView(row)
            if (addDivider) {
                card.addView(View(this).apply {
                    setBackgroundColor(Color.parseColor("#1D1D24"))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(4); bottomMargin = dp(4)
                })
            }
            return sw
        }

        fun makeCardSlider(
            card: LinearLayout,
            title: String,
            minVal: Int,
            maxVal: Int,
            initial: Int,
            addDivider: Boolean,
            formatter: (Int) -> String
        ): Pair<TextView, SeekBar> {
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(2))
            }
            val nameTv = TextView(this).apply {
                text = title
                setTextColor(Color.parseColor("#E4E4E7"))
                textSize = 12.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val valTv = TextView(this).apply {
                text = formatter(initial)
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#38BDF8"))
                setPadding(dp(8), dp(2), dp(8), dp(2))
                background = pillDrawable("#181822", "#2C2C3A", dp(8).toFloat())
            }
            top.addView(nameTv)
            top.addView(valTv)
            val seek = SeekBar(this).apply {
                max = maxVal - minVal
                progress = (initial - minVal).coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        valTv.text = formatter(minVal + p)
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            card.addView(top)
            card.addView(seek, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(2) })
            if (addDivider) {
                card.addView(View(this).apply {
                    setBackgroundColor(Color.parseColor("#1D1D24"))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(4); bottomMargin = dp(4)
                })
            }
            return valTv to seek
        }

        // Section 1: Feedback & Haptics
        val feedbackCard = addSectionCard("FEEDBACK & HAPTICS", "#4ADE80")
        val cbHaptics = makeSwitchRow(feedbackCard, "Touch & Fire Recoil Haptics", "Live gunfire recoil & crisp button vibration", hapticsEnabled, true)
        val cbRumble = makeSwitchRow(feedbackCard, "PC Game Rumble", "Xbox vibration sent from PC games", rumbleEnabled, true)
        val (hapLbl, hapSeek) = makeCardSlider(feedbackCard, "Haptic Strength", 0, 100, (hapticIntensity * 100f).roundToInt(), false) {
            if (it == 0) "OFF" else "$it%"
        }
        hapSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                hapLbl.text = if (p == 0) "OFF" else "$p%"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                val p = s?.progress ?: 100
                Haptics.preview(this@MainActivity, p / 100f)
            }
        })

        // Section 2: Layout & Controls
        val layoutCard = addSectionCard("LAYOUT & SIZING", "#FB923C")
        val slotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(6))
        }
        slotRow.addView(TextView(this).apply {
            text = "Player Slot"
            textSize = 12.5f
            setTextColor(Color.parseColor("#E4E4E7"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        var selectedSlot = preferredPlayerSlot
        val slotBtns = ArrayList<Button>()
        val slotOptions = listOf(-1 to "AUTO", 0 to "P1", 1 to "P2", 2 to "P3", 3 to "P4")
        fun styleSlotBtns() {
            slotBtns.forEachIndexed { idx, btn ->
                val active = slotOptions[idx].first == selectedSlot
                btn.setTextColor(if (active) Color.BLACK else Color.parseColor("#D4D4D8"))
                btn.background = pillDrawable(
                    if (active) "#4ADE80" else "#1A1A22",
                    if (active) "#4ADE80" else "#2E2E3A",
                    dp(8).toFloat()
                )
            }
        }
        for ((slotVal, slotLabel) in slotOptions) {
            val b = Button(this).apply {
                text = slotLabel
                isAllCaps = false
                textSize = 10.5f
                setPadding(dp(8), dp(2), dp(8), dp(2))
                minWidth = 0
                minimumWidth = 0
                minHeight = dp(28)
                minimumHeight = dp(28)
                setOnClickListener {
                    selectedSlot = slotVal
                    styleSlotBtns()
                }
            }
            slotBtns.add(b)
            slotRow.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(4) })
        }
        styleSlotBtns()
        layoutCard.addView(slotRow)
        layoutCard.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1D1D24"))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(2); bottomMargin = dp(4)
        })
        val cbSwapKbm = makeSwitchRow(layoutCard, "KBM: Swap W/S ↔ A/D Sides", "Flip pitch/engine and roll/weapons clusters", kbmSwapSides, true)
        val cbPadKbm = makeSwitchRow(layoutCard, "PAD → All Games (KBM)", "Mirror Xbox sticks/buttons for web games", padKbmMirror, true)
        val (ctrlLbl, ctrlSeek) = makeCardSlider(layoutCard, "Control Size", 75, 122, (controlScale * 100f).roundToInt(), true) { "$it%" }
        val (iconLbl, iconSeek) = makeCardSlider(layoutCard, "Icon Size", 65, 135, (iconScale * 100f).roundToInt(), false) { "$it%" }

        // Section 3: Sensitivity & Aim
        val sensCard = addSectionCard("SENSITIVITY & AIM", "#38BDF8")
        val (dzLbl, dzSeek) = makeCardSlider(sensCard, "Stick Deadzone", 0, 25, (stickDeadzone * 100f).roundToInt(), true) { "$it%" }
        val (rsLbl, rsSeek) = makeCardSlider(sensCard, "Camera Stick Speed (RS)", 20, 150, (rightStickSensitivity * 100f).roundToInt(), true) { "${"%.2f".format(it / 100f)}x" }
        val (gyroLbl, gyroSeek) = makeCardSlider(sensCard, "Gyro / Flight Sensitivity", 50, 300, (gyroSensitivity * 100f).roundToInt(), true) { "${"%.2f".format(it / 100f)}x" }
        val (mouseLbl, mouseSeek) = makeCardSlider(sensCard, "Trackpad / Aim Speed", 50, 400, (mouseSensitivity * 100f).roundToInt(), false) { "${"%.2f".format(it / 100f)}x" }

        val dialog = darkDialogBuilder()
            .setTitle("X-PRIME • Settings")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                hapticsEnabled = cbHaptics.isChecked
                hapticIntensity = hapSeek.progress / 100f
                rumbleEnabled = cbRumble.isChecked
                kbmSwapSides = cbSwapKbm.isChecked
                padKbmMirror = cbPadKbm.isChecked
                preferredPlayerSlot = selectedSlot
                controlScale = (75 + ctrlSeek.progress) / 100f
                iconScale = (65 + iconSeek.progress) / 100f
                stickDeadzone = dzSeek.progress / 100f
                rightStickSensitivity = (20 + rsSeek.progress) / 100f
                gyroSensitivity = (50 + gyroSeek.progress) / 100f
                mouseSensitivity = (50 + mouseSeek.progress) / 100f
                savePreferences()
                applySettingsToViews()
            }
            .setNeutralButton("Reset Defaults", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                cbHaptics.isChecked = DEFAULT_HAPTICS
                cbRumble.isChecked = DEFAULT_RUMBLE
                hapSeek.progress = (DEFAULT_HAPTIC_INTENSITY * 100f).roundToInt()
                cbSwapKbm.isChecked = DEFAULT_KBM_SWAP
                cbPadKbm.isChecked = DEFAULT_PAD_KBM
                selectedSlot = -1
                styleSlotBtns()
                ctrlSeek.progress = (DEFAULT_CONTROL_SCALE * 100f).roundToInt() - 75
                iconSeek.progress = (DEFAULT_ICON_SCALE * 100f).roundToInt() - 65
                dzSeek.progress = (DEFAULT_DEADZONE * 100f).roundToInt()
                rsSeek.progress = (DEFAULT_RS_SENS * 100f).roundToInt() - 20
                gyroSeek.progress = (DEFAULT_GYRO_SENS * 100f).roundToInt() - 50
                mouseSeek.progress = (DEFAULT_MOUSE_SENS * 100f).roundToInt() - 50

                hapLbl.text = "100%"
                ctrlLbl.text = "100%"
                iconLbl.text = "100%"
                dzLbl.text = "8%"
                rsLbl.text = "0.55x"
                gyroLbl.text = "1.35x"
                mouseLbl.text = "1.60x"

                hapticsEnabled = DEFAULT_HAPTICS
                hapticIntensity = DEFAULT_HAPTIC_INTENSITY
                rumbleEnabled = DEFAULT_RUMBLE
                kbmSwapSides = DEFAULT_KBM_SWAP
                padKbmMirror = DEFAULT_PAD_KBM
                preferredPlayerSlot = -1
                controlScale = DEFAULT_CONTROL_SCALE
                iconScale = DEFAULT_ICON_SCALE
                stickDeadzone = DEFAULT_DEADZONE
                rightStickSensitivity = DEFAULT_RS_SENS
                gyroSensitivity = DEFAULT_GYRO_SENS
                mouseSensitivity = DEFAULT_MOUSE_SENS
                savePreferences()
                applySettingsToViews()
            }
        }
        dialog.show()
    }

    private fun showKbmProfileDialog() {
        val currentId = KbmProfiles.getActiveProfileId(this)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            setBackgroundColor(Color.parseColor("#0B0B0F"))
        }
        scroll.addView(root)

        root.addView(TextView(this).apply {
            text = "Choose a game preset or remap individual buttons."
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, dp(10))
        })

        var dlg: AlertDialog? = null
        for (p in KbmProfiles.PROFILES) {
            val active = p.id == currentId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = pillDrawable(
                    if (active) "#162409" else "#121218",
                    if (active) "#76B900" else "#262632",
                    dp(12).toFloat()
                )
                setOnClickListener {
                    KbmProfiles.setActiveProfileId(this@MainActivity, p.id)
                    kbmView.reloadProfile()
                    Haptics.doublePulse(this@MainActivity, hapticsEnabled)
                    Toast.makeText(this@MainActivity, "KBM Profile: ${p.title}", Toast.LENGTH_SHORT).show()
                    dlg?.dismiss()
                }
            }
            card.addView(TextView(this).apply {
                text = (if (active) "● " else "") + p.title
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (active) Color.parseColor("#A3E635") else Color.WHITE)
            })
            card.addView(TextView(this).apply {
                text = p.description
                textSize = 10.5f
                setTextColor(Color.parseColor("#8A8A93"))
            })
            root.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }

        dlg = darkDialogBuilder()
            .setTitle("KBM Game Profiles")
            .setView(scroll)
            .setPositiveButton("Remap Buttons") { _, _ -> showKbmRemapPickerDialog() }
            .setNeutralButton("Reset Profile") { _, _ ->
                KbmProfiles.resetProfileOverrides(this, currentId)
                kbmView.reloadProfile()
                Toast.makeText(this, "Profile reset to defaults", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .create()
        dlg.show()
    }

    private fun showKbmRemapPickerDialog() {
        val currentId = KbmProfiles.getActiveProfileId(this)
        val buttons = kbmView.getRemappableButtons()
        val labels = buttons.map { "${it.second}  →  [${it.third.uppercase()}]" }.toTypedArray()
        darkDialogBuilder()
            .setTitle("Remap • ${KbmProfiles.getProfileMeta(currentId).shortName}")
            .setItems(labels) { _, which ->
                val (id, curLabel, curBind) = buttons[which]
                showEditKeyBindDialog(currentId, id, curLabel, curBind)
            }
            .setNegativeButton("Back") { _, _ -> showKbmProfileDialog() }
            .show()
    }

    private fun showEditKeyBindDialog(profileId: String, controlId: String, curLabel: String, curBind: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(6))
        }
        val labelInput = EditText(this).apply {
            setText(curLabel)
            hint = "Button Label (e.g. FIRE, FLAPS)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        val keyInput = EditText(this).apply {
            setText(curBind)
            hint = "Keys (e.g. lmb, rmb, space, shift, g, f)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
        }
        box.addView(TextView(this).apply {
            text = "Button Label"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
        })
        box.addView(labelInput)
        box.addView(TextView(this).apply {
            text = "PC Key(s) — comma separated (lmb, rmb, space, shift, ctrl, alt, tab, esc, a–z, 0–9)"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(10), 0, 0)
        })
        box.addView(keyInput)

        darkDialogBuilder()
            .setTitle("Edit Button")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val newLabel = labelInput.text.toString().trim().uppercase().ifEmpty { curLabel }
                val rawKeys = keyInput.text.toString().trim()
                val (kind, keys) = KbmProfiles.parseBindingInput(rawKeys)
                if (keys.isEmpty()) {
                    Toast.makeText(this, "Enter at least one valid key", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val sub = keys.joinToString("•").uppercase()
                KbmProfiles.saveUserOverride(
                    this, profileId, controlId,
                    KbmProfiles.KeyOverride(newLabel, sub, keys, kind)
                )
                kbmView.reloadProfile()
                Toast.makeText(this, "$newLabel → ${keys.joinToString("+").uppercase()}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTypeTextDialog() {
        val input = EditText(this).apply {
            hint = "Type text for PC..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#52525B"))
            inputType = InputType.TYPE_CLASS_TEXT
        }
        darkDialogBuilder()
            .setTitle("Send Text")
            .setView(input)
            .setPositiveButton("Send") { _, _ ->
                val txt = input.text.toString()
                if (txt.isNotEmpty()) client.sendText(txt)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onConnectionChanged(
        connected: Boolean,
        verified: Boolean,
        pcName: String?,
        rttMs: Int,
        xboxReady: Boolean,
        viaUsb: Boolean,
        slot: Int,
        playerCount: Int
    ) {
        val dotColor = when {
            connected && verified -> "#22C55E"
            connected && !verified -> "#F59E0B"
            else -> "#EF4444"
        }
        (statusDot.background as? GradientDrawable)?.setColor(Color.parseColor(dotColor))
        if (::wifiSwitch.isInitialized) {
            wifiSwitch.isChecked = connected && verified
        }

        if (!connected) {
            didAutoCalOnConnect = false
            connectText.text = "Connect"
            connectText.setTextColor(Color.parseColor("#D4D4D4"))
            return
        }
        val tag = if (viaUsb) "USB" else "Wi-Fi"
        if (!verified) {
            connectText.text = "Wait ($tag)..."
            connectText.setTextColor(Color.parseColor("#FBBF24"))
            return
        }
        val pingText = if (rttMs >= 0) " ${rttMs}ms" else ""
        val modeNote = if (xboxReady) "" else " [KBM]"
        val pTag = if (slot in 0 until Protocol.MAX_PLAYERS) "P${slot + 1} • " else ""
        connectText.text = "$pTag$tag • ${pcName ?: "PC"}$pingText$modeNote"
        connectText.setTextColor(Color.WHITE)
        client.sendPadKbmMirror(padKbmMirror)
        if (!didAutoCalOnConnect && ::flightView.isInitialized) {
            didAutoCalOnConnect = true
            flightView.autoCalibrate()
        }
    }

    private fun updateLiveDebugText(t: FlightView.Telemetry) {
        val tv = liveDebugText ?: return
        tv.text = String.format(
            "RAW:  Pitch %+6.1f°   Roll %+6.1f°\n" +
                "ZERO: Pitch %+6.1f°   Roll %+6.1f°\n" +
                "CAL:  Pitch %+6.1f°   Roll %+6.1f°\n" +
                "OUT:  Pitch %+6.2f    Roll %+6.2f",
            t.rawPitchDeg, t.rawRollDeg,
            t.neutralPitchDeg, t.neutralRollDeg,
            t.calPitchDeg, t.calRollDeg,
            t.outPitch, t.outRoll
        )
    }

    private fun showTiltDebugDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        scroll.addView(layout)

        val telemetryBox = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(Color.parseColor("#4ADE80"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = pillDrawable("#0E0E11", "#28282E", dp(10).toFloat())
        }
        liveDebugText = telemetryBox
        updateLiveDebugText(flightView.currentTelemetry)
        layout.addView(telemetryBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val invertRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cbInvPitch = CheckBox(this).apply {
            text = "Invert Pitch"
            setTextColor(Color.WHITE)
            isChecked = tiltConfig.invertPitch
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked ->
                tiltConfig = tiltConfig.copy(invertPitch = checked)
                flightView.tiltConfig = tiltConfig
                savePreferences()
            }
        }
        val cbInvRoll = CheckBox(this).apply {
            text = "Invert Roll"
            setTextColor(Color.WHITE)
            isChecked = tiltConfig.invertRoll
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked ->
                tiltConfig = tiltConfig.copy(invertRoll = checked)
                flightView.tiltConfig = tiltConfig
                savePreferences()
            }
        }
        invertRow.addView(cbInvPitch)
        invertRow.addView(cbInvRoll)
        layout.addView(invertRow)

        fun makeLiveSlider(
            title: String,
            minVal: Int,
            maxVal: Int,
            initial: Int,
            formatter: (Int) -> String,
            onChange: (Int) -> Unit
        ): Pair<TextView, SeekBar> {
            val label = TextView(this).apply {
                text = "$title: ${formatter(initial)}"
                setTextColor(Color.parseColor("#E4E4E7"))
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
            }
            val seek = SeekBar(this).apply {
                max = maxVal - minVal
                progress = (initial - minVal).coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        val v = minVal + p
                        label.text = "$title: ${formatter(v)}"
                        if (fromUser) {
                            onChange(v)
                            flightView.tiltConfig = tiltConfig
                            savePreferences()
                        }
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            layout.addView(label)
            layout.addView(seek)
            return label to seek
        }

        val (rngLbl, rngSeek) = makeLiveSlider(
            "Tilt Range (Sensitivity)", 10, 50, tiltConfig.rangeDeg.roundToInt(),
            { "±$it°  (${"%.2f".format(25f / it)}x)" },
            { v -> tiltConfig = tiltConfig.copy(rangeDeg = v.toFloat()) }
        )
        val (dzLbl, dzSeek) = makeLiveSlider(
            "Deadzone (Auto-Level)", 0, 100, (tiltConfig.deadzoneDeg * 10f).roundToInt(),
            { "${"%.1f".format(it / 10f)}°" },
            { v -> tiltConfig = tiltConfig.copy(deadzoneDeg = v / 10f) }
        )
        val (smLbl, smSeek) = makeLiveSlider(
            "Smoothing (EMA α)", 10, 100, (tiltConfig.smoothingAlpha * 100f).roundToInt(),
            { "${"%.2f".format(it / 100f)}" },
            { v -> tiltConfig = tiltConfig.copy(smoothingAlpha = v / 100f) }
        )

        val dialog = darkDialogBuilder()
            .setTitle("Tilt Controls • Debug & Tune")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .setNeutralButton("Calibrate Now", null)
            .setNegativeButton("Reset Defaults", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                flightView.calibrateZero()
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                tiltConfig = FlightView.TiltConfig()
                cbInvPitch.isChecked = DEFAULT_TILT_INV_P
                cbInvRoll.isChecked = DEFAULT_TILT_INV_R
                rngSeek.progress = DEFAULT_TILT_RANGE.roundToInt() - 10
                dzSeek.progress = (DEFAULT_TILT_DZ * 10f).roundToInt()
                smSeek.progress = (DEFAULT_TILT_SMOOTH * 100f).roundToInt() - 10
                rngLbl.text = "Tilt Range (Sensitivity): ±25°  (1.00x)"
                dzLbl.text = "Deadzone (Auto-Level): 3.0°"
                smLbl.text = "Smoothing (EMA α): 0.35"
                flightView.tiltConfig = tiltConfig
                savePreferences()
            }
        }
        dialog.setOnDismissListener {
            liveDebugText = null
        }
        dialog.show()
    }

    override fun onDiscovered(pcs: List<Protocol.DiscoveredPc>) {
        discoveredPcs = pcs
        refreshDiscoveryListUi()
    }

    override fun onRumble(large: Float, small: Float) {
        val intensity = max(large, small * 0.75f).coerceIn(0f, 1f)
        Haptics.rumble(this, rumbleEnabled, intensity)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
