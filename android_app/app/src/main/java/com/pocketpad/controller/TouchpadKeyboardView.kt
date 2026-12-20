package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-black OLED 3D BGMI-style ergonomic Keyboard + Look-Around Trackpad.
 *
 * Default layout (matches classic mobile driving / flight controls):
 * - LEFT thumb:  Vertical ▲ W / ▼ S 3D domes, plus BOOST (T) & BRAKE (V+B) on the outer left edge
 * - RIGHT thumb: Horizontal ◀ A / ▶ D 3D domes, plus FIRE (Space), MSL (F), FLARE (X) around them
 * - TOP strip:   Compact system / flight / utility pills (G/THR-, Q, E, GEAR L, LOCK Z, CAM Tab, RST R, ESC)
 * - CENTER:      Multi-touch look-around glass trackpad (1-finger move/tap = left click, 2-finger scroll) + TYPE
 *
 * Supports multi-touch and smooth thumb sliding between W/S and between A/D.
 */
class TouchpadKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), SensorEventListener {

    interface ActionListener {
        fun onMouseMove(dx: Float, dy: Float)
        fun onMouseButton(btn: String, down: Boolean)
        fun onMouseScroll(dy: Float)
        fun onKey(key: String, down: Boolean)
        fun onRequestTypeText()
    }

    var actionListener: ActionListener? = null
    var onRequestProfileDialog: (() -> Unit)? = null
    var hapticsEnabled: Boolean = true
    var mouseSensitivity: Float = 1.6f
    var iconScale: Float = 1.0f
    var controlScale: Float = 1.0f
    var swapSides: Boolean = false // false = W/S Left & A/D Right (BGMI style); true = swapped
    var activeProfileId: String = KbmProfiles.getActiveProfileId(context)
    var gyroCameraEnabled: Boolean = KbmProfiles.isGyroDefaultFor(activeProfileId)
    var gyroCameraSensitivity: Float = 1.35f

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var sensorsActive = false
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 9.81f
    private var lastGyroNs = 0L
    // Adaptive 1€ Filter (same silky smoothing engine as Viper 11 FLY mode!)
    private val gyroYawFilter = OneEuroFilter(minCutoff = 1.25f, beta = 2.6f)
    private val gyroPitchFilter = OneEuroFilter(minCutoff = 1.25f, beta = 2.6f)
    private var gyroRemX = 0f
    private var gyroRemY = 0f
    private var activeMouseCounts = HashMap<String, Int>()

    fun startSensors() {
        if (sensorsActive || !gyroCameraEnabled || gyroSensor == null) return
        sensorsActive = true
        lastGyroNs = 0L
        gyroYawFilter.reset()
        gyroPitchFilter.reset()
        gyroRemX = 0f
        gyroRemY = 0f
        sm.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
        if (gravitySensor != null) {
            sm.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stopSensors() {
        if (!sensorsActive) return
        sensorsActive = false
        sm.unregisterListener(this)
        lastGyroNs = 0L
        gyroYawFilter.reset()
        gyroPitchFilter.reset()
        gyroRemX = 0f
        gyroRemY = 0f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent) {
        if (!gyroCameraEnabled || visibility != VISIBLE) return
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY -> {
                gravX = event.values[0]
                gravY = event.values[1]
                gravZ = event.values[2]
            }
            Sensor.TYPE_ACCELEROMETER -> {
                gravX = gravX * 0.85f + event.values[0] * 0.15f
                gravY = gravY * 0.85f + event.values[1] * 0.15f
                gravZ = gravZ * 0.85f + event.values[2] * 0.15f
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (lastGyroNs == 0L) {
                    lastGyroNs = event.timestamp
                    return
                }
                val dt = ((event.timestamp - lastGyroNs) * 1e-9f).coerceIn(0.001f, 0.05f)
                lastGyroNs = event.timestamp

                val wx = event.values[0]
                val wy = event.values[1]
                val wz = event.values[2]

                val gLen = sqrt(gravX * gravX + gravY * gravY + gravZ * gravZ).coerceAtLeast(1f)
                val ux = gravX / gLen
                val uy = gravY / gLen
                val uz = gravZ / gLen

                // World-UP yaw rate works at ANY hold angle (flat, 45°, or upright)
                val yawRate = wx * ux + wy * uy + wz * uz

                // Screen-right pitch rate respects landscape orientation (ROTATION_90 vs ROTATION_270)
                @Suppress("DEPRECATION")
                val rot = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
                val pitchRate = if (rot == Surface.ROTATION_270) -wy else wy

                // Built-in AI Instructor stabilizer for Gyro aim:
                // 1) Micro-shake deadzone, 2) Spike clamp (prevents sudden jerks), 3) Adaptive 1€ smoothing
                val dz = 0.024f
                val maxRate = 3.2f
                val yClamped = yawRate.coerceIn(-maxRate, maxRate)
                val pClamped = pitchRate.coerceIn(-maxRate, maxRate)
                val yClean = if (abs(yClamped) < dz) 0f else (yClamped - kotlin.math.sign(yClamped) * dz)
                val pClean = if (abs(pClamped) < dz) 0f else (pClamped - kotlin.math.sign(pClamped) * dz)

                val smoothYaw = gyroYawFilter.filter(yClean, event.timestamp)
                val smoothPitch = gyroPitchFilter.filter(pClean, event.timestamp)

                val gain = 560f * gyroCameraSensitivity.coerceIn(0.4f, 3.0f) * dt
                gyroRemX += -smoothYaw * gain
                gyroRemY += smoothPitch * gain
                if (hypot(gyroRemX, gyroRemY) >= 0.35f) {
                    val sendX = gyroRemX
                    val sendY = gyroRemY
                    gyroRemX = 0f
                    gyroRemY = 0f
                    actionListener?.onMouseMove(sendX, sendY)
                }
            }
        }
    }

    fun reloadProfile() {
        resetAllTouches()
        activeProfileId = KbmProfiles.getActiveProfileId(context)
        gyroCameraEnabled = KbmProfiles.isGyroDefaultFor(activeProfileId)
        if (gyroCameraEnabled && visibility == VISIBLE) startSensors() else stopSensors()
        refreshLayout()
    }

    fun getRemappableButtons(): List<Triple<String, String, String>> {
        return controls
            .filter { it.kind == "key" || it.kind == "mouse" || it.kind == "combo" }
            .filter { it.id != "mb_left" && it.id != "mb_right" && it.id != "enter_ok" }
            .map {
                Triple(it.id, it.label, it.keys.joinToString(", "))
            }
    }

    private val trackpadRect = RectF()

    private data class PadControl(
        val id: String,
        val label: String,
        val sub: String,
        val keys: List<String>,  // Supports simultaneous combos (e.g. V + B for airbrake+brake)
        val kind: String,        // "key" | "mouse" | "type"
        val isDome: Boolean,
        val arrowDir: String = "", // "UP" | "DN" | "L" | "R"
        val icon: String = "",
        val accent: Int = Color.WHITE,
        val isSlideGroup: String = "", // "WS" | "AD"
        val rect: RectF = RectF(),
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    )

    private val controls = ArrayList<PadControl>()
    private val pointerControls = HashMap<Int, PadControl>()
    private val activeKeyCounts = HashMap<String, Int>()

    private val trackpadPointers = LinkedHashMap<Int, Pair<Float, Float>>()
    private val trackpadRightSide = HashMap<Int, Boolean>() // true = started on right half (counter-balance polarity in WT AIR)
    private var trackpadDownTime = 0L
    private var trackpadMovedDist = 0f
    private var maxTrackpadFingers = 0

    // BGMI-style hold-and-drag FIRE to aim while firing!
    private var fireDragPointerId = MotionEvent.INVALID_POINTER_ID
    private var fireLastX = 0f
    private var fireLastY = 0f
    private var fireOffsetX = 0f
    private var fireOffsetY = 0f

    // BOOST auto-lock (cruise mode: keeps T + Shift held without holding your finger)
    private var boostLocked = false
    private var lastBoostTapMs = 0L

    // Safety hold-guard for Y EJCT so accidental taps/slips never eject you
    private val ejectHoldDelayMs = 400L
    private var ejectPointerId = MotionEvent.INVALID_POINTER_ID
    private var ejectDownTime = 0L
    private var ejectArmed = false
    private val ejectRunnable = Runnable {
        if (ejectPointerId != MotionEvent.INVALID_POINTER_ID && !ejectArmed) {
            ejectArmed = true
            Haptics.heavy(context, hapticsEnabled)
            val ej = controls.firstOrNull { it.id == "r2_y" }
            if (ej != null) for (k in ej.keys) emitKeyCounted(k, true)
            else emitKeyCounted("y", true)
            invalidate()
        }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subPaint = Ui3D.makeSubTextPaint()
    private val arrowPath = Path()

    private val dp: Float get() = resources.displayMetrics.density

    fun refreshLayout() {
        if (width > 0 && height > 0) {
            layoutControls(width.toFloat(), height.toFloat())
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(w: Float, h: Float) {
        controls.clear()
        if (activeProfileId == "wt_air") {
            layoutWarThunderAir(w, h)
            applyProfileOverrides()
            return
        }
        val sc = controlScale.coerceIn(0.78f, 1.22f)
        val pad = min(w, h) * 0.030f

        data class TopSpec(val key: String, val label: String, val sub: String, val color: Int)

        // ==== SINGLE CLEAN TOP SYSTEM BAR (6 pills only -> frees ~105px vertical room!) ====
        // Dangerous controls (PAUSE/ESC, EJECT/Y, RESET/R) stay isolated at outer corners.
        val topH = h * 0.080f
        val topY = pad * 0.50f
        val topGap = w * 0.010f
        val dangerGap = w * 0.036f

        val sysSpecs = listOf(
            TopSpec("esc", "PAUSE", "ESC", Color.parseColor("#FF4545")),
            TopSpec("y", "EJECT", "Y • HOLD", Color.parseColor("#FF2A2A")),
            TopSpec("i", "SALUTE", "I", Color.parseColor("#38BDF8")),
            TopSpec("t", "LAUNCH", "T", Color.parseColor("#FB923C")),
            TopSpec("n", "AUTO", "N", Color.parseColor("#1E90FF")),
            TopSpec("tab", "CAM", "TAB", Color.parseColor("#60A5FA")),
            TopSpec("o", "DAY/NT", "O", Color.parseColor("#E2E8F0")),
            TopSpec("r", "RESET", "R", Color.parseColor("#FFD800"))
        )
        val sysW = (w - pad * 2f - topGap * 5f - dangerGap * 2f) / sysSpecs.size
        var curTopX = pad
        sysSpecs.forEachIndexed { idx, spec ->
            val id = if (spec.key == "y") "r2_y" else "top_${spec.key}"
            controls.add(
                PadControl(
                    id = id, label = spec.label, sub = spec.sub, keys = listOf(spec.key),
                    kind = "key", isDome = false, accent = spec.color,
                    rect = RectF(curTopX, topY, curTopX + sysW, topY + topH)
                )
            )
            curTopX += sysW + if (idx == 1 || idx == sysSpecs.size - 2) dangerGap else topGap
        }

        // Playing region below the single system row
        val bodyTop = topY + topH + pad * 0.65f
        val bodyBottom = h - pad
        val bodyMidY = (bodyTop + bodyBottom) * 0.5f

        // ==== FUNCTIONALLY GROUPED ZERO-OVERLAP CLUSTERS ====
        // LEFT  = Engine / Brakes / Landing  +  Pitch (W/S) & Rudder (Q/E)
        // RIGHT = Weapons / Targeting / Lock +  Roll (A/D) & Fire
        // CENTER = Huge LOOK / MOUSE trackpad + L / TYPE / R
        val bigR = (min(w * 0.064f, h * 0.132f) * sc).coerceAtMost(min(w * 0.072f, h * 0.144f))
        val sideR = (bigR * 0.62f).coerceAtMost(h * 0.090f)
        val actR = (bigR * 0.70f).coerceAtMost(h * 0.096f)
        val innerGap = dp * 12f
        val colPillH = (h * 0.062f).coerceIn(dp * 24f, dp * 31f)
        val colPillW = sideR * 2.0f

        val wsSide = bigR * 1.92f
        val wsBlockW = colPillW + innerGap + wsSide
        val adBlockW = wsSide + innerGap + wsSide + innerGap + actR * 2.15f

        val wsOnLeft = !swapSides
        val wsZoneStart = if (wsOnLeft) pad else (w - pad - wsBlockW)
        val adZoneStart = if (wsOnLeft) (w - pad - adBlockW) else pad

        // ---- LEFT CLUSTER: ENGINE / BRAKE / GEAR STACK + RUDDER (Q/E) & PITCH (W/S) ----
        val outerX = if (wsOnLeft) (wsZoneStart + colPillW * 0.5f) else (wsZoneStart + wsBlockW - colPillW * 0.5f)
        val wsX = if (wsOnLeft) (wsZoneStart + colPillW + innerGap + wsSide * 0.5f) else (wsZoneStart + wsSide * 0.5f)

        val stackAvailH = bodyBottom - bodyTop
        val stackContentH = colPillH * 4f + sideR * 4f
        val stackGap = ((stackAvailH - stackContentH) / 5f).coerceIn(dp * 4f, dp * 10f)
        val stackTotalH = stackContentH + stackGap * 5f
        var sy = bodyMidY - stackTotalH * 0.5f

        // 1. BOOST Auto-Lock pill
        controls.add(
            PadControl(
                id = "boost_lock", label = "LOCK", sub = "", keys = emptyList(),
                kind = "boost_lock", isDome = false, accent = Color.parseColor("#FB923C"),
                rect = RectF(outerX - colPillW * 0.5f, sy, outerX + colPillW * 0.5f, sy + colPillH)
            )
        )
        sy += colPillH + stackGap

        // 2. BOOST dome (T + Shift)
        controls.add(
            PadControl(
                id = "boost", label = "BOOST", sub = "T•SHF", keys = listOf("t", "shift"),
                kind = "key", isDome = true, icon = "flame", accent = Color.parseColor("#FB923C"),
                cx = outerX, cy = sy + sideR, radius = sideR
            )
        )
        sy += sideR * 2f + stackGap

        // 3. SLOW pill (G • THR−) right beneath BOOST!
        controls.add(
            PadControl(
                id = "top_g", label = "SLOW", sub = "G•THR−", keys = listOf("g"),
                kind = "key", isDome = false, accent = Color.parseColor("#FB923C"),
                rect = RectF(outerX - colPillW * 0.5f, sy, outerX + colPillW * 0.5f, sy + colPillH)
            )
        )
        sy += colPillH + stackGap

        // 4. BRAKE dome (V + B)
        controls.add(
            PadControl(
                id = "brake", label = "BRAKE", sub = "V•B", keys = listOf("v", "b"),
                kind = "key", isDome = true, accent = Color.parseColor("#F87171"),
                cx = outerX, cy = sy + sideR, radius = sideR
            )
        )
        sy += sideR * 2f + stackGap

        // 5. Wheel BRK pill (B) right beneath BRAKE
        controls.add(
            PadControl(
                id = "top_b", label = "BRK", sub = "B", keys = listOf("b"),
                kind = "key", isDome = false, accent = Color.parseColor("#F87171"),
                rect = RectF(outerX - colPillW * 0.5f, sy, outerX + colPillW * 0.5f, sy + colPillH)
            )
        )
        sy += colPillH + stackGap

        // 6. Landing GEAR pill (L) right beneath Wheel Brake (ground ops together!)
        controls.add(
            PadControl(
                id = "top_l", label = "GEAR", sub = "L", keys = listOf("l"),
                kind = "key", isDome = false, accent = Color.parseColor("#4ADE80"),
                rect = RectF(outerX - colPillW * 0.5f, sy, outerX + colPillW * 0.5f, sy + colPillH)
            )
        )

        // RUDDER (Q / E) twin pills right above W/S steering column!
        val rudGap = dp * 6f
        val rudW = (wsSide - rudGap) * 0.5f
        val rudH = colPillH * 1.06f
        val wsPairGap = dp * 16f
        val wsGroupH = rudH + dp * 12f + wsSide * 2f + wsPairGap
        val rudTop = (bodyMidY - wsGroupH * 0.5f).coerceAtLeast(bodyTop + dp * 4f)
        controls.add(
            PadControl(
                id = "top_q", label = "RUD L", sub = "Q", keys = listOf("q"),
                kind = "key", isDome = false, accent = Color.parseColor("#D4D4D8"),
                rect = RectF(wsX - wsSide * 0.5f, rudTop, wsX - wsSide * 0.5f + rudW, rudTop + rudH)
            )
        )
        controls.add(
            PadControl(
                id = "top_e", label = "RUD R", sub = "E", keys = listOf("e"),
                kind = "key", isDome = false, accent = Color.parseColor("#D4D4D8"),
                rect = RectF(wsX + rudGap * 0.5f, rudTop, wsX + wsSide * 0.5f, rudTop + rudH)
            )
        )

        val wCy = rudTop + rudH + dp * 12f + wsSide * 0.5f
        val sCy = wCy + wsSide + wsPairGap
        controls.add(
            PadControl(
                id = "w", label = "W", sub = "", keys = listOf("w"),
                kind = "key", isDome = false, arrowDir = "UP", accent = Color.WHITE,
                isSlideGroup = "WS",
                rect = RectF(wsX - wsSide * 0.5f, wCy - wsSide * 0.5f, wsX + wsSide * 0.5f, wCy + wsSide * 0.5f),
                cx = wsX, cy = wCy, radius = wsSide * 0.5f
            )
        )
        controls.add(
            PadControl(
                id = "s", label = "S", sub = "", keys = listOf("s"),
                kind = "key", isDome = false, arrowDir = "DN", accent = Color.WHITE,
                isSlideGroup = "WS",
                rect = RectF(wsX - wsSide * 0.5f, sCy - wsSide * 0.5f, wsX + wsSide * 0.5f, sCy + wsSide * 0.5f),
                cx = wsX, cy = sCy, radius = wsSide * 0.5f
            )
        )

        // ---- RIGHT CLUSTER: WEAPONS / TARGETING / LOCK + ROLL (A/D) & FIRE ----
        val aX: Float
        val dX: Float
        val fireX: Float
        if (wsOnLeft) {
            // Normal BGMI: [ A ][ D ][ FIRE ]
            aX = adZoneStart + wsSide * 0.5f
            dX = aX + wsSide + innerGap
            fireX = dX + wsSide * 0.5f + innerGap + actR * 1.07f
        } else {
            // Swapped: [ FIRE ][ A ][ D ]
            fireX = adZoneStart + actR * 1.07f
            aX = fireX + actR * 1.07f + innerGap + wsSide * 0.5f
            dX = aX + wsSide + innerGap
        }

        // Row A: Targeting & Prep pills aligned directly above their matching combat domes!
        // SEEKER (U) -> F (MSL) | LASER (K) -> FLARE (X) | ARM (J) -> LOCK (Z)
        val wpnTop = bodyTop + dp * 6f
        val wpnH = colPillH * 1.08f
        val wpnW = (actR * 2.02f)
        controls.add(
            PadControl(
                id = "r2_u", label = "SEEKER", sub = "U", keys = listOf("u"),
                kind = "key", isDome = false, accent = Color.parseColor("#FB923C"),
                rect = RectF(aX - wpnW * 0.5f, wpnTop, aX + wpnW * 0.5f, wpnTop + wpnH)
            )
        )
        controls.add(
            PadControl(
                id = "r2_k", label = "LASER", sub = "K", keys = listOf("k"),
                kind = "key", isDome = false, accent = Color.parseColor("#4ADE80"),
                rect = RectF(dX - wpnW * 0.5f, wpnTop, dX + wpnW * 0.5f, wpnTop + wpnH)
            )
        )
        controls.add(
            PadControl(
                id = "r2_j", label = "ARM", sub = "J", keys = listOf("j"),
                kind = "key", isDome = false, accent = Color.parseColor("#FACC15"),
                rect = RectF(fireX - wpnW * 0.5f, wpnTop, fireX + wpnW * 0.5f, wpnTop + wpnH)
            )
        )

        // Row B: Primary Combat Domes right underneath their prep pills
        val actY = wpnTop + wpnH + dp * 14f + actR * 0.96f
        controls.add(
            PadControl(
                id = "msl", label = "F", sub = "MSL/EX", keys = listOf("f"),
                kind = "key", isDome = true, icon = "missile", accent = Color.parseColor("#FB923C"),
                cx = aX, cy = actY, radius = actR * 0.94f
            )
        )
        controls.add(
            PadControl(
                id = "flare", label = "FLARE", sub = "X", keys = listOf("x"),
                kind = "key", isDome = true, icon = "flare", accent = Color.parseColor("#FACC15"),
                cx = dX, cy = actY, radius = actR * 0.94f
            )
        )
        controls.add(
            PadControl(
                id = "zlock", label = "LOCK", sub = "Z", keys = listOf("z"),
                kind = "key", isDome = true, icon = "eye", accent = Color.parseColor("#38BDF8"),
                cx = fireX, cy = actY, radius = actR * 0.94f
            )
        )

        // Row C: Roll (A / D square Xbox 3D) + FIRE (hold-and-drag aim)
        val adY = (bodyBottom - wsSide * 0.58f).coerceAtLeast(actY + actR * 0.94f + dp * 16f + wsSide * 0.5f)
        controls.add(
            PadControl(
                id = "a", label = "A", sub = "", keys = listOf("a"),
                kind = "key", isDome = false, arrowDir = "L", accent = Color.WHITE,
                isSlideGroup = "AD",
                rect = RectF(aX - wsSide * 0.5f, adY - wsSide * 0.5f, aX + wsSide * 0.5f, adY + wsSide * 0.5f),
                cx = aX, cy = adY, radius = wsSide * 0.5f
            )
        )
        controls.add(
            PadControl(
                id = "d", label = "D", sub = "", keys = listOf("d"),
                kind = "key", isDome = false, arrowDir = "R", accent = Color.WHITE,
                isSlideGroup = "AD",
                rect = RectF(dX - wsSide * 0.5f, adY - wsSide * 0.5f, dX + wsSide * 0.5f, adY + wsSide * 0.5f),
                cx = dX, cy = adY, radius = wsSide * 0.5f
            )
        )
        val fireCy = ((actY + actR * 0.94f + dp * 14f + actR * 1.06f) + adY) * 0.48f
        controls.add(
            PadControl(
                id = "fire", label = "FIRE", sub = "SPACE", keys = listOf("space"),
                kind = "key", isDome = true, icon = "target", accent = Color.parseColor("#F87171"),
                cx = fireX, cy = fireCy, radius = actR * 1.06f
            )
        )

        // ==== CENTER: Exact non-overlapping LOOK / MOUSE Glass Trackpad ====
        val centerLeft = if (wsOnLeft) (wsZoneStart + wsBlockW + pad * 0.9f) else (adZoneStart + adBlockW + pad * 0.9f)
        val centerRight = if (wsOnLeft) (adZoneStart - pad * 0.9f) else (wsZoneStart - pad * 0.9f)
        if (centerRight - centerLeft > dp * 80f) {
            val utilH = h * 0.105f
            val utilGap = pad * 0.55f
            trackpadRect.set(centerLeft, bodyTop + pad * 0.25f, centerRight, bodyBottom - utilH - utilGap)

            val uY1 = trackpadRect.bottom + utilGap
            val uW = (trackpadRect.width() - utilGap * 3f) / 4f
            controls.add(
                PadControl(
                    id = "mb_left", label = "L", sub = "", keys = listOf("left"),
                    kind = "mouse", isDome = false, rect = RectF(trackpadRect.left, uY1, trackpadRect.left + uW, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "type", label = "TYPE", sub = "", keys = emptyList(),
                    kind = "type", isDome = false, rect = RectF(trackpadRect.left + uW + utilGap, uY1, trackpadRect.left + uW * 2f + utilGap, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "enter_ok", label = "OK", sub = "ENTER", keys = listOf("enter"),
                    kind = "key", isDome = false, accent = Color.parseColor("#4ADE80"),
                    rect = RectF(trackpadRect.left + uW * 2f + utilGap * 2f, uY1, trackpadRect.left + uW * 3f + utilGap * 2f, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "mb_right", label = "R", sub = "", keys = listOf("right"),
                    kind = "mouse", isDome = false, rect = RectF(trackpadRect.right - uW, uY1, trackpadRect.right, bodyBottom)
                )
            )
            // Compact Game-Profile + Gyro Camera toggle pills at top-center of trackpad
            val pMeta = KbmProfiles.getProfileMeta(activeProfileId)
            val gap = dp * 6f
            val avail = (trackpadRect.width() - dp * 16f).coerceAtLeast(dp * 120f)
            val pW = (avail * 0.56f).coerceIn(dp * 84f, dp * 138f)
            val gW = (avail * 0.40f).coerceIn(dp * 66f, dp * 102f)
            val totalW = pW + gap + gW
            val startX = trackpadRect.centerX() - totalW * 0.5f
            val pH = dp * 24f
            val pTop = trackpadRect.top + dp * 8f
            controls.add(
                PadControl(
                    id = "kbm_profile", label = "${pMeta.shortName} ▾", sub = "", keys = emptyList(),
                    kind = "profile", isDome = false, accent = Color.parseColor("#76B900"),
                    rect = RectF(startX, pTop, startX + pW, pTop + pH)
                )
            )
            controls.add(
                PadControl(
                    id = "kbm_gyro",
                    label = if (gyroCameraEnabled) "GYRO ON" else "GYRO OFF",
                    sub = "",
                    keys = emptyList(),
                    kind = "gyro_toggle",
                    isDome = false,
                    accent = if (gyroCameraEnabled) Color.parseColor("#92E000") else Color.parseColor("#94A3B8"),
                    rect = RectF(startX + pW + gap, pTop, startX + totalW, pTop + pH)
                )
            )
        } else {
            trackpadRect.setEmpty()
        }

        // Apply active game profile & user custom key overrides
        applyProfileOverrides()
    }

    private fun applyProfileOverrides() {
        for (i in controls.indices) {
            val c = controls[i]
            if (c.kind != "key" && c.kind != "mouse" && c.kind != "combo") continue
            val ov = KbmProfiles.getEffectiveOverride(context, activeProfileId, c.id) ?: continue
            controls[i] = c.copy(
                label = if (ov.label.isNotEmpty()) ov.label else c.label,
                sub = ov.sub,
                keys = if (ov.keys.isNotEmpty()) ov.keys else c.keys,
                kind = ov.kind
            )
        }
    }

    /**
     * Dedicated War Thunder Air Cockpit layout (Simplified / Relative controls):
     * - Top bar:   PAUSE | BAIL (hold)  |  HOVER FLAPS GEAR AIRBK SMOKE MAP VIEW SCORE  |  RLOAD
     * - Left wing: [LOCK/WEP + PITCH ▲/▼ (PgDn/PgUp)]  +  [YAW L/R (Q/E) + THROTTLE ▲/▼ (W/S)]
     * - Center:    Wide Gyro/Touch Aim Trackpad + [WT AIR ▾ | GYRO ON] + [L | LOOK C | TYPE | OK | R]
     * - Right wing:[BOMB | ROCKET | ZOOM | TGT]  +  [ROLL L/R (A/D)]  +  [GIANT FIRE (LMB•1•2)]
     */
    private fun layoutWarThunderAir(w: Float, h: Float) {
        val sc = controlScale.coerceIn(0.78f, 1.22f)
        val pad = min(w, h) * 0.026f

        data class TopSpec(val id: String, val key: List<String>, val label: String, val sub: String, val color: Int)

        val topH = (h * 0.082f).coerceIn(dp * 30f, dp * 42f)
        val topY = pad * 0.50f
        val topGap = w * 0.0065f
        val dangerGap = w * 0.024f

        val topSpecs = listOf(
            TopSpec("top_esc", listOf("p"), "PAUSE", "P", Color.parseColor("#FF4545")),
            TopSpec("r2_y", listOf("j"), "BAIL", "J•HOLD", Color.parseColor("#FF2A2A")),
            TopSpec("wt_hover", listOf("alt", "h"), "HOVER", "ALT+H", Color.parseColor("#38BDF8")),
            TopSpec("wt_flaps", listOf("f"), "FLAPS", "F", Color.parseColor("#4ADE80")),
            TopSpec("wt_gear", listOf("g"), "GEAR", "G", Color.parseColor("#86EFAC")),
            TopSpec("wt_airbk", listOf("alt", "z"), "HUD", "ALT+Z", Color.parseColor("#FB923C")),
            TopSpec("wt_smoke", listOf("u"), "LOCK U", "U", Color.parseColor("#FACC15")),
            TopSpec("wt_map", listOf("m"), "MAP", "M", Color.parseColor("#60A5FA")),
            TopSpec("wt_view", listOf("mmb"), "LOOK", "MMB", Color.parseColor("#C084FC")),
            TopSpec("wt_score", listOf("n"), "STATS", "N", Color.parseColor("#E2E8F0")),
            TopSpec("wt_rload", listOf("esc"), "ESC", "MENU", Color.parseColor("#FFD800"))
        )
        val totalGaps = topGap * (topSpecs.size - 3) + dangerGap * 2f
        val pillW = (w - pad * 2f - totalGaps) / topSpecs.size
        var tx = pad
        topSpecs.forEachIndexed { idx, spec ->
            controls.add(
                PadControl(
                    id = spec.id, label = spec.label, sub = spec.sub, keys = spec.key,
                    kind = "key", isDome = false, accent = spec.color,
                    rect = RectF(tx, topY, tx + pillW, topY + topH)
                )
            )
            tx += pillW + if (idx == 1 || idx == topSpecs.size - 2) dangerGap else topGap
        }

        val bodyTop = topY + topH + pad * 0.7f
        val bodyBottom = h - pad
        val bodyH = bodyBottom - bodyTop
        val bodyMidY = (bodyTop + bodyBottom) * 0.5f

        val gap = dp * 10f
        val sq = (min(w * 0.088f, bodyH * 0.34f) * sc).coerceIn(dp * 48f, dp * 86f)
        val pitW = (sq * 0.90f).coerceIn(dp * 46f, dp * 78f)
        val pitH = (sq * 0.90f).coerceIn(dp * 46f, dp * 78f)
        val lockH = (h * 0.062f).coerceIn(dp * 22f, dp * 30f)
        val wepR = (pitW * 0.44f).coerceIn(dp * 21f, dp * 34f)

        // ==== LEFT WING: [LOCK + WEP + PITCH ▲/▼]  +  [YAW L/R + THR ▲/▼] ====
        val leftX1 = pad + pitW * 0.5f
        val leftX2 = pad + pitW + gap + sq * 0.5f
        val leftEnd = pad + pitW + gap + sq

        // Outer left column: LOCK -> WEP -> PIT ▲ (PgDn) -> PIT ▼ (PgUp)
        val lGap = dp * 8f
        val col1H = lockH + lGap + wepR * 2f + lGap + pitH * 2f + lGap
        var ly = (bodyMidY - col1H * 0.5f).coerceAtLeast(bodyTop)
        controls.add(
            PadControl(
                id = "boost_lock", label = "LOCK", sub = "", keys = emptyList(),
                kind = "boost_lock", isDome = false, accent = Color.parseColor("#FB923C"),
                rect = RectF(leftX1 - pitW * 0.5f, ly, leftX1 + pitW * 0.5f, ly + lockH)
            )
        )
        ly += lockH + lGap
        controls.add(
            PadControl(
                id = "boost", label = "WEP", sub = "W", keys = listOf("w"),
                kind = "key", isDome = true, icon = "flame", accent = Color.parseColor("#FB923C"),
                cx = leftX1, cy = ly + wepR, radius = wepR
            )
        )
        ly += wepR * 2f + lGap
        controls.add(
            PadControl(
                id = "pit_up", label = "PGDN", sub = "PIT ▲", keys = listOf("pgdn"),
                kind = "key", isDome = false, arrowDir = "UP", accent = Color.parseColor("#38BDF8"),
                isSlideGroup = "PIT",
                rect = RectF(leftX1 - pitW * 0.5f, ly, leftX1 + pitW * 0.5f, ly + pitH),
                cx = leftX1, cy = ly + pitH * 0.5f, radius = pitW * 0.5f
            )
        )
        ly += pitH + lGap
        controls.add(
            PadControl(
                id = "pit_dn", label = "PGUP", sub = "PIT ▼", keys = listOf("pgup"),
                kind = "key", isDome = false, arrowDir = "DN", accent = Color.parseColor("#38BDF8"),
                isSlideGroup = "PIT",
                rect = RectF(leftX1 - pitW * 0.5f, ly, leftX1 + pitW * 0.5f, ly + pitH),
                cx = leftX1, cy = ly + pitH * 0.5f, radius = pitW * 0.5f
            )
        )

        // Inner left column: YAW L/R (Q/E) above big square THR + (W) / THR − (S)
        val yawH = lockH * 1.18f
        val yawGap = dp * 5f
        val yawW = (sq - yawGap) * 0.5f
        val wsGap = dp * 12f
        val col2H = yawH + dp * 10f + sq * 2f + wsGap
        val col2Top = (bodyMidY - col2H * 0.5f).coerceAtLeast(bodyTop)
        controls.add(
            PadControl(
                id = "top_q", label = "YAW L", sub = "Q", keys = listOf("q"),
                kind = "key", isDome = false, accent = Color.parseColor("#E2E8F0"),
                rect = RectF(leftX2 - sq * 0.5f, col2Top, leftX2 - sq * 0.5f + yawW, col2Top + yawH)
            )
        )
        controls.add(
            PadControl(
                id = "top_e", label = "YAW R", sub = "E", keys = listOf("e"),
                kind = "key", isDome = false, accent = Color.parseColor("#E2E8F0"),
                rect = RectF(leftX2 + yawGap * 0.5f, col2Top, leftX2 + sq * 0.5f, col2Top + yawH)
            )
        )
        val wTop = col2Top + yawH + dp * 10f
        controls.add(
            PadControl(
                id = "w", label = "THR +", sub = "W", keys = listOf("w"),
                kind = "key", isDome = false, arrowDir = "UP", accent = Color.WHITE,
                isSlideGroup = "WS",
                rect = RectF(leftX2 - sq * 0.5f, wTop, leftX2 + sq * 0.5f, wTop + sq),
                cx = leftX2, cy = wTop + sq * 0.5f, radius = sq * 0.5f
            )
        )
        val sTop = wTop + sq + wsGap
        controls.add(
            PadControl(
                id = "s", label = "THR −", sub = "S", keys = listOf("s"),
                kind = "key", isDome = false, arrowDir = "DN", accent = Color.WHITE,
                isSlideGroup = "WS",
                rect = RectF(leftX2 - sq * 0.5f, sTop, leftX2 + sq * 0.5f, sTop + sq),
                cx = leftX2, cy = sTop + sq * 0.5f, radius = sq * 0.5f
            )
        )

        // ==== RIGHT WING: [BOMB | ROCKET | ZOOM | TGT] + [ROLL A / D] + [GIANT FIRE] ====
        val fireR = (min(w * 0.068f, bodyH * 0.21f) * sc).coerceIn(dp * 38f, dp * 64f)
        val rightW = sq * 2f + gap * 2f + fireR * 2.05f
        val rightStart = w - pad - rightW
        val aX = rightStart + sq * 0.5f
        val dX = aX + sq + gap
        val fireX = dX + sq * 0.5f + gap + fireR * 1.04f

        // Upper Ordnance & Sight Row: BOMB (2) | ROCKET (3) | ZOOM (Num 0) + TARGET pill
        val ordR = (min(sq * 0.44f, bodyH * 0.145f)).coerceIn(dp * 24f, dp * 40f)
        val ordY = bodyTop + ordR + dp * 6f
        controls.add(
            PadControl(
                id = "wt_bomb", label = "BOMB", sub = "2", keys = listOf("2"),
                kind = "key", isDome = true, icon = "missile", accent = Color.parseColor("#FB923C"),
                cx = aX, cy = ordY, radius = ordR
            )
        )
        controls.add(
            PadControl(
                id = "wt_rkt", label = "ROCKET", sub = "3", keys = listOf("3"),
                kind = "key", isDome = true, icon = "flare", accent = Color.parseColor("#FACC15"),
                cx = dX, cy = ordY, radius = ordR
            )
        )
        controls.add(
            PadControl(
                id = "wt_zoom", label = "ZOOM", sub = "NUM 0", keys = listOf("num0"),
                kind = "key", isDome = true, icon = "eye", accent = Color.parseColor("#38BDF8"),
                cx = fireX, cy = ordY, radius = ordR
            )
        )

        // TARGET quick pill tucked neatly between ord row and ROLL buttons
        val tgtTop = ordY + ordR + dp * 10f
        val tgtH = (lockH * 1.05f).coerceIn(dp * 22f, dp * 30f)
        val adW = sq * 2f + gap
        controls.add(
            PadControl(
                id = "wt_tgt", label = "TARGET  •  TAB", sub = "", keys = listOf("tab"),
                kind = "key", isDome = false, accent = Color.parseColor("#FACC15"),
                rect = RectF(aX - sq * 0.5f, tgtTop, aX - sq * 0.5f + adW, tgtTop + tgtH)
            )
        )

        // Roll A / D square buttons
        val adCy = (bodyBottom - sq * 0.52f).coerceAtLeast(tgtTop + tgtH + dp * 10f + sq * 0.5f)
        controls.add(
            PadControl(
                id = "a", label = "ROLL L", sub = "A", keys = listOf("a"),
                kind = "key", isDome = false, arrowDir = "L", accent = Color.WHITE,
                isSlideGroup = "AD",
                rect = RectF(aX - sq * 0.5f, adCy - sq * 0.5f, aX + sq * 0.5f, adCy + sq * 0.5f),
                cx = aX, cy = adCy, radius = sq * 0.5f
            )
        )
        controls.add(
            PadControl(
                id = "d", label = "ROLL R", sub = "D", keys = listOf("d"),
                kind = "key", isDome = false, arrowDir = "R", accent = Color.WHITE,
                isSlideGroup = "AD",
                rect = RectF(dX - sq * 0.5f, adCy - sq * 0.5f, dX + sq * 0.5f, adCy + sq * 0.5f),
                cx = dX, cy = adCy, radius = sq * 0.5f
            )
        )

        // GIANT Primary FIRE dome (LMB = Small + Large + Additional guns!)
        val fireCy = ((tgtTop + bodyBottom) * 0.5f).coerceIn(ordY + ordR + fireR + dp * 10f, bodyBottom - fireR - dp * 2f)
        controls.add(
            PadControl(
                id = "fire", label = "FIRE", sub = "LMB", keys = listOf("lmb"),
                kind = "mouse", isDome = true, icon = "target", accent = Color.parseColor("#FF3B3B"),
                cx = fireX, cy = fireCy, radius = fireR
            )
        )

        // ==== CENTER: Wide Aim / Gyro-Look Trackpad + Utility Row ====
        val cLeft = leftEnd + pad * 0.9f
        val cRight = rightStart - pad * 0.9f
        if (cRight - cLeft > dp * 90f) {
            val utilH = (h * 0.102f).coerceIn(dp * 34f, dp * 46f)
            val utilGap = pad * 0.45f
            trackpadRect.set(cLeft, bodyTop + pad * 0.2f, cRight, bodyBottom - utilH - utilGap)

            val uY1 = trackpadRect.bottom + utilGap
            val uW = (trackpadRect.width() - utilGap * 4f) / 5f
            controls.add(
                PadControl(
                    id = "mb_left", label = "L", sub = "", keys = listOf("left"),
                    kind = "mouse", isDome = false, rect = RectF(cLeft, uY1, cLeft + uW, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "wt_look", label = "LOOK", sub = "DEL", keys = listOf("del"),
                    kind = "key", isDome = false, accent = Color.parseColor("#38BDF8"),
                    rect = RectF(cLeft + uW + utilGap, uY1, cLeft + uW * 2f + utilGap, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "type", label = "TYPE", sub = "", keys = emptyList(),
                    kind = "type", isDome = false, rect = RectF(cLeft + (uW + utilGap) * 2f, uY1, cLeft + uW * 3f + utilGap * 2f, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "enter_ok", label = "OK", sub = "ENTER", keys = listOf("enter"),
                    kind = "key", isDome = false, accent = Color.parseColor("#4ADE80"),
                    rect = RectF(cLeft + (uW + utilGap) * 3f, uY1, cLeft + uW * 4f + utilGap * 3f, bodyBottom)
                )
            )
            controls.add(
                PadControl(
                    id = "mb_right", label = "R", sub = "", keys = listOf("right"),
                    kind = "mouse", isDome = false, rect = RectF(cRight - uW, uY1, cRight, bodyBottom)
                )
            )

            // Clean Mouse Aim top bar: [ WT AIR ▾ ] [ GYRO ON / OFF ] + wide-gap bottom-thumb [ ◀ LEFT ]   [ RIGHT ▶ ]!
            val pMeta = KbmProfiles.getProfileMeta(activeProfileId)
            val pGap = dp * 6f
            val avail = (trackpadRect.width() - dp * 14f).coerceAtLeast(dp * 140f)
            val pW = (avail * 0.48f).coerceIn(dp * 80f, dp * 134f)
            val gW = (avail * 0.44f).coerceIn(dp * 68f, dp * 108f)
            val startX = trackpadRect.centerX() - (pW + pGap + gW) * 0.5f
            val pH = dp * 26f
            val pTop = trackpadRect.top + dp * 8f
            controls.add(
                PadControl(
                    id = "kbm_profile", label = "${pMeta.shortName} ▾", sub = "", keys = emptyList(),
                    kind = "profile", isDome = false, accent = Color.parseColor("#76B900"),
                    rect = RectF(startX, pTop, startX + pW, pTop + pH)
                )
            )
            controls.add(
                PadControl(
                    id = "kbm_gyro",
                    label = if (gyroCameraEnabled) "GYRO ON" else "GYRO OFF",
                    sub = "",
                    keys = emptyList(),
                    kind = "gyro_toggle",
                    isDome = false,
                    accent = if (gyroCameraEnabled) Color.parseColor("#92E000") else Color.parseColor("#94A3B8"),
                    rect = RectF(startX + pW + pGap, pTop, startX + pW + pGap + gW, pTop + pH)
                )
            )
            // Wide-gap side-by-side ◀ LEFT   ...   RIGHT ▶ steering/level buttons inside aim pad
            val lrW = (trackpadRect.width() * 0.27f).coerceIn(dp * 76f, dp * 116f)
            val lrH = dp * 38f
            val lrGap = (trackpadRect.width() * 0.26f).coerceIn(dp * 68f, dp * 124f)
            val lrBot = trackpadRect.bottom - dp * 28f
            val lrTop = lrBot - lrH
            controls.add(
                PadControl(
                    id = "wt_level_l", label = "◀ LEFT", sub = "", keys = listOf("a"),
                    kind = "level_plane", isDome = false, accent = Color.parseColor("#92E000"),
                    rect = RectF(trackpadRect.centerX() - lrGap * 0.5f - lrW, lrTop, trackpadRect.centerX() - lrGap * 0.5f, lrBot)
                )
            )
            controls.add(
                PadControl(
                    id = "wt_level_r", label = "RIGHT ▶", sub = "", keys = listOf("d"),
                    kind = "level_plane", isDome = false, accent = Color.parseColor("#92E000"),
                    rect = RectF(trackpadRect.centerX() + lrGap * 0.5f, lrTop, trackpadRect.centerX() + lrGap * 0.5f + lrW, lrBot)
                )
            )
        } else {
            trackpadRect.setEmpty()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        // Subtle center (or full-screen in WT AIR!) look-around glass trackpad
        if (!trackpadRect.isEmpty) {
            val isFullAim = activeProfileId == "wt_air"
            val padActive = trackpadPointers.isNotEmpty()
            if (isFullAim) {
                // Full-screen OLED capacitive aim canvas behind all floating cockpit controls
                val fullRect = RectF(4f * dp, trackpadRect.top - 4f * dp, width - 4f * dp, height - 4f * dp)
                fillPaint.color = Color.parseColor("#050608")
                canvas.drawRoundRect(fullRect, 14f * dp, 14f * dp, fillPaint)

                // Subtle full-width micro-dot aiming grid
                fillPaint.color = Color.parseColor("#181A1F")
                for (c in 1..9) {
                    val dx = fullRect.left + fullRect.width() * (c / 10f)
                    for (r in 1..4) {
                        val dy = fullRect.top + fullRect.height() * (r / 5f)
                        canvas.drawCircle(dx, dy, 1.3f * dp, fillPaint)
                    }
                }
                strokePaint.strokeWidth = (if (padActive) 1.5f else 0.9f) * dp
                strokePaint.color = if (padActive) Color.argb(120, 118, 185, 0) else Color.parseColor("#1C2218")
                canvas.drawRoundRect(fullRect, 14f * dp, 14f * dp, strokePaint)
            } else {
                val rad = 16f * dp
                fillPaint.color = Color.parseColor("#08080B")
                canvas.drawRoundRect(trackpadRect, rad, rad, fillPaint)

                // Micro-dot grid
                fillPaint.color = Color.parseColor("#1B1B20")
                for (c in 1..3) {
                    val dx = trackpadRect.left + trackpadRect.width() * (c / 4f)
                    for (r in 1..3) {
                        val dy = trackpadRect.top + trackpadRect.height() * (r / 4f)
                        canvas.drawCircle(dx, dy, 1.4f * dp, fillPaint)
                    }
                }
                strokePaint.strokeWidth = (if (padActive) 1.4f else 1f) * dp
                strokePaint.color = if (padActive) Color.parseColor("#52525B") else Color.parseColor("#222228")
                canvas.drawRoundRect(trackpadRect, rad, rad, strokePaint)
            }

            // Finger glow indicator (clean uniform green in WT AIR full-screen mouse trackpad)
            for ((_, pt) in trackpadPointers) {
                fillPaint.color = if (isFullAim) Color.argb(34, 146, 224, 0) else Color.argb(38, 255, 255, 255)
                canvas.drawCircle(pt.first, pt.second, 22f * dp, fillPaint)
                strokePaint.strokeWidth = 1.2f * dp
                strokePaint.color = if (isFullAim) Color.argb(165, 146, 224, 0) else Color.argb(145, 255, 255, 255)
                canvas.drawCircle(pt.first, pt.second, 22f * dp, strokePaint)
            }

            subPaint.textSize = 9f * dp
            subPaint.color = if (isFullAim && gyroCameraEnabled) Color.parseColor("#76B900") else Color.parseColor("#52525B")
            val padHint = when {
                isFullAim -> "CURSOR AIM + INSTRUCTOR  •  HOLD ◀/▶ TO STEER  •  2F = THR"
                else -> "LOOK / MOUSE"
            }
            canvas.drawText(padHint, trackpadRect.centerX(), trackpadRect.bottom - 10f * dp, subPaint)
        }

        // Draw all 3D domes & beveled keycaps
        val activeIds = pointerControls.values.map { it.id }.toHashSet()
        for (c in controls) {
            val pressed = c.id in activeIds || (c.id == "boost" && boostLocked)
            if (c.isDome) {
                drawDomeControl(canvas, c, pressed)
                if (c.id == "fire" && pressed) {
                    val half = c.radius * 0.96f
                    val glowR = half * 0.48f
                    strokePaint.strokeWidth = 1.6f * dp
                    strokePaint.color = Color.argb(150, 248, 113, 113)
                    canvas.drawRoundRect(
                        c.cx - half * 1.18f, c.cy - half * 1.18f,
                        c.cx + half * 1.18f, c.cy + half * 1.18f,
                        glowR * 1.18f, glowR * 1.18f, strokePaint
                    )
                    val ox = fireOffsetX.coerceIn(-c.radius * 0.55f, c.radius * 0.55f)
                    val oy = fireOffsetY.coerceIn(-c.radius * 0.55f, c.radius * 0.55f)
                    if (hypot(ox, oy) > 4f * dp) {
                        fillPaint.color = Color.argb(190, 255, 255, 255)
                        canvas.drawCircle(c.cx + ox, c.cy + oy, 4.5f * dp, fillPaint)
                    }
                }
            } else if (c.arrowDir.isNotEmpty()) {
                // Rounded-square Xbox 3D movement buttons (W/S/A/D + Pitch PGDN/PGUP)
                Ui3D.drawXboxSquare3D(
                    canvas, c.rect, c.rect.width() * 0.24f, c.accent, pressed, dp,
                    fillPaint, strokePaint
                )
                val yOff = if (pressed) 2.2f * dp else -0.6f * dp
                val tint = if (pressed) Color.BLACK else c.accent
                val s = (c.radius * 0.37f * iconScale).coerceIn(c.radius * 0.26f, c.radius * 0.46f)
                drawArrowGlyph(canvas, c.cx, c.cy - c.radius * 0.14f + yOff, s, c.arrowDir, tint)
                subPaint.textSize = (c.radius * 0.22f).coerceIn(dp * 8f, dp * 12f)
                subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#D4D4D8")
                canvas.drawText(c.label, c.cx, c.cy + c.radius * 0.64f + yOff, subPaint)
            } else {
                val isEsc = c.id == "top_esc"
                val isEject = c.id == "r2_y"
                val isBoostLock = c.id == "boost_lock"
                val isGyroToggle = c.id == "kbm_gyro"
                val visuallyPressed = when {
                    isEject -> ejectArmed
                    isBoostLock -> boostLocked
                    isGyroToggle -> gyroCameraEnabled
                    else -> pressed
                }
                val labelText = if (isBoostLock && boostLocked) "LOCKED" else c.label
                val sqR = min(c.rect.width(), c.rect.height()) * 0.26f
                Ui3D.drawXboxSquare3D(
                    canvas, c.rect, sqR,
                    if (isEsc) Color.parseColor("#F87171") else c.accent,
                    visuallyPressed, dp, fillPaint, strokePaint
                )
                // Safety hold progress bar clipped neatly inside rounded-square EJECT
                if (isEject && ejectPointerId != MotionEvent.INVALID_POINTER_ID && !ejectArmed) {
                    val progress = ((System.currentTimeMillis() - ejectDownTime).toFloat() / ejectHoldDelayMs)
                        .coerceIn(0f, 1f)
                    arrowPath.reset()
                    arrowPath.addRoundRect(c.rect, sqR, sqR, Path.Direction.CW)
                    canvas.save()
                    canvas.clipPath(arrowPath)
                    fillPaint.color = Color.argb(135, 239, 68, 68)
                    canvas.drawRect(
                        c.rect.left, c.rect.top,
                        c.rect.left + c.rect.width() * progress,
                        c.rect.bottom,
                        fillPaint
                    )
                    canvas.restore()
                    postInvalidateOnAnimation()
                }
                val yOff = if (visuallyPressed) 1.8f * dp else -0.4f * dp
                textPaint.textSize = min(c.rect.height() * 0.34f, c.rect.width() * 0.22f) * iconScale.coerceIn(0.8f, 1.2f)
                textPaint.letterSpacing = 0.05f
                textPaint.color = if (visuallyPressed) Color.BLACK else c.accent
                val textY = if (c.sub.isNotEmpty()) c.rect.centerY() - 1.5f * dp + yOff
                            else c.rect.centerY() + textPaint.textSize * 0.35f + yOff
                canvas.drawText(labelText, c.rect.centerX(), textY, textPaint)
                if (c.sub.isNotEmpty()) {
                    subPaint.textSize = c.rect.height() * 0.19f
                    subPaint.color = when {
                        visuallyPressed -> Color.parseColor("#171717")
                        isEject -> Color.parseColor("#FCA5A5")
                        else -> Color.parseColor("#8A8A93")
                    }
                    canvas.drawText(c.sub, c.rect.centerX(), c.rect.bottom - 5.5f * dp + yOff, subPaint)
                }
                textPaint.letterSpacing = 0f
            }
        }
    }

    private fun drawDomeControl(canvas: Canvas, c: PadControl, pressed: Boolean) {
        val locked = c.id == "boost" && boostLocked
        val physicallyDown = pointerControls.values.any { it.id == c.id }
        val active = physicallyDown || locked
        val half = c.radius * 0.94f
        val sqRect = RectF(c.cx - half, c.cy - half, c.cx + half, c.cy + half)
        Ui3D.drawXboxSquare3D(
            canvas, sqRect, half * 0.48f, c.accent,
            pressed = active, dp = dp,
            fillPaint = fillPaint, strokePaint = strokePaint
        )
        val tint = if (active) Color.BLACK else c.accent

        when {
            c.arrowDir.isNotEmpty() -> {
                // Big BGMI-style filled directional arrow + tiny key letter
                val s = (c.radius * 0.38f * iconScale).coerceIn(c.radius * 0.26f, c.radius * 0.48f)
                drawArrowGlyph(canvas, c.cx, c.cy - c.radius * 0.09f, s, c.arrowDir, tint)
                subPaint.textSize = c.radius * 0.24f
                subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#8A8A93")
                canvas.drawText(c.label, c.cx, c.cy + c.radius * 0.62f, subPaint)
            }
            c.icon.isNotEmpty() -> {
                val maxIcon = c.radius * 0.56f
                val iSize = (c.radius * 0.46f * iconScale).coerceAtMost(maxIcon)
                Ui3D.drawIcon(canvas, c.icon, c.cx, c.cy - c.radius * 0.22f, iSize, tint, iconPaint)
                textPaint.textSize = c.radius * 0.26f
                textPaint.color = if (pressed) Color.BLACK else Color.WHITE
                canvas.drawText(c.label, c.cx, c.cy + c.radius * 0.42f, textPaint)
                if (c.sub.isNotEmpty()) {
                    val subLabel = if (c.id == "boost" && boostLocked) "LOCKED" else c.sub
                    subPaint.textSize = c.radius * 0.19f
                    subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#737373")
                    canvas.drawText(subLabel, c.cx, c.cy + c.radius * 0.70f, subPaint)
                }
            }
            else -> {
                textPaint.textSize = c.radius * 0.30f
                textPaint.color = if (pressed) Color.BLACK else c.accent
                canvas.drawText(c.label, c.cx, c.cy + textPaint.textSize * 0.10f, textPaint)
                if (c.sub.isNotEmpty()) {
                    subPaint.textSize = c.radius * 0.22f
                    subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#737373")
                    canvas.drawText(c.sub, c.cx, c.cy + c.radius * 0.48f, subPaint)
                }
            }
        }
    }

    private fun drawArrowGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, dir: String, color: Int) {
        canvas.save()
        canvas.translate(cx, cy)
        when (dir) {
            "DN" -> canvas.rotate(180f)
            "L" -> canvas.rotate(-90f)
            "R" -> canvas.rotate(90f)
        }
        arrowPath.reset()
        arrowPath.moveTo(0f, -s)
        arrowPath.lineTo(s * 0.92f, -s * 0.02f)
        arrowPath.lineTo(s * 0.36f, -s * 0.02f)
        arrowPath.lineTo(s * 0.36f, s * 0.88f)
        arrowPath.lineTo(-s * 0.36f, s * 0.88f)
        arrowPath.lineTo(-s * 0.36f, -s * 0.02f)
        arrowPath.lineTo(-s * 0.92f, -s * 0.02f)
        arrowPath.close()
        fillPaint.color = color
        canvas.drawPath(arrowPath, fillPaint)
        canvas.restore()
    }

    private fun emitKeyCounted(k: String, down: Boolean) {
        val prev = activeKeyCounts[k] ?: 0
        if (down) {
            activeKeyCounts[k] = prev + 1
            if (prev == 0) actionListener?.onKey(k, true)
        } else {
            val next = (prev - 1).coerceAtLeast(0)
            if (next == 0) {
                activeKeyCounts.remove(k)
                if (prev > 0) actionListener?.onKey(k, false)
            } else {
                activeKeyCounts[k] = next
            }
        }
    }

    private fun emitMouseCounted(rawBtn: String, down: Boolean) {
        val m = KbmProfiles.normalizeMouseToken(rawBtn)
        val prev = activeMouseCounts[m] ?: 0
        if (down) {
            activeMouseCounts[m] = prev + 1
            if (prev == 0) actionListener?.onMouseButton(m, true)
        } else {
            val next = (prev - 1).coerceAtLeast(0)
            if (next == 0) {
                activeMouseCounts.remove(m)
                if (prev > 0) actionListener?.onMouseButton(m, false)
            } else {
                activeMouseCounts[m] = next
            }
        }
    }

    private fun setBoostLock(locked: Boolean) {
        if (boostLocked == locked) return
        boostLocked = locked
        val b = controls.firstOrNull { it.id == "boost" }
        val keys = b?.keys?.ifEmpty { listOf("t", "shift") } ?: listOf("t", "shift")
        for (tok in keys) {
            if (b?.kind == "mouse" || KbmProfiles.isMouseToken(tok)) emitMouseCounted(tok, locked)
            else emitKeyCounted(tok, locked)
        }
        Haptics.doublePulse(context, hapticsEnabled)
    }

    private fun levelPlaneCenter(releaseRoll: Boolean = true) {
        // Zero gyro filters, clear sub-pixel residuals, and optionally release roll/pitch/yaw keys
        gyroYawFilter.reset()
        gyroPitchFilter.reset()
        gyroRemX = 0f
        gyroRemY = 0f
        lastGyroNs = 0L
        if (releaseRoll) {
            for (k in listOf("a", "d", "q", "e", "pgup", "pgdn")) {
                if (k in activeKeyCounts) {
                    activeKeyCounts.remove(k)
                    actionListener?.onKey(k, false)
                }
            }
        }
        Haptics.doublePulse(context, hapticsEnabled)
        invalidate()
    }

    private fun emitControl(c: PadControl, down: Boolean) {
        when (c.kind) {
            "key" -> for (k in c.keys) emitKeyCounted(k, down)
            "mouse" -> for (m in c.keys) emitMouseCounted(m, down)
            "combo" -> for (tok in c.keys) {
                if (KbmProfiles.isMouseToken(tok)) emitMouseCounted(tok, down)
                else emitKeyCounted(tok, down)
            }
            "type" -> if (down) actionListener?.onRequestTypeText()
            "profile" -> if (down) onRequestProfileDialog?.invoke()
            "level_plane" -> {
                // Hold to bank/steer left (A) or right (D) while Gyro stays ON; quick tap levels straight!
                for (k in c.keys) emitKeyCounted(k, down)
                if (down) levelPlaneCenter(releaseRoll = false)
            }
            "gyro_toggle" -> if (down) {
                gyroCameraEnabled = !gyroCameraEnabled
                if (gyroCameraEnabled && visibility == VISIBLE) startSensors() else stopSensors()
                Haptics.doublePulse(context, hapticsEnabled)
                refreshLayout()
            }
            "boost_lock" -> if (down) setBoostLock(!boostLocked)
        }
    }

    private fun hitControl(x: Float, y: Float): PadControl? {
        var bestDome: PadControl? = null
        var bestDist = Float.MAX_VALUE
        for (c in controls) {
            if (c.isDome) {
                val d = hypot(x - c.cx, y - c.cy)
                if (d <= c.radius * 1.16f && d < bestDist) {
                    bestDist = d
                    bestDome = c
                }
            }
        }
        if (bestDome != null) return bestDome
        for (c in controls) {
            if (!c.isDome) {
                val margin = if (c.arrowDir.isNotEmpty()) 10f else 4f
                if (x >= c.rect.left - margin && x <= c.rect.right + margin &&
                    y >= c.rect.top - margin && y <= c.rect.bottom + margin
                ) {
                    return c
                }
            }
        }
        return null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val hit = hitControl(x, y)
                if (hit != null) {
                    pointerControls[pid] = hit
                    if (hit.id == "r2_y") {
                        // Safety guard: require 400ms intentional hold before emitting Y eject
                        ejectPointerId = pid
                        ejectDownTime = System.currentTimeMillis()
                        ejectArmed = false
                        removeCallbacks(ejectRunnable)
                        postDelayed(ejectRunnable, ejectHoldDelayMs)
                        Haptics.click(context, hapticsEnabled)
                        invalidate()
                        return true
                    }
                    when (hit.id) {
                        "boost_lock" -> {
                            emitControl(hit, true)
                            invalidate()
                            return true
                        }
                        "boost" -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBoostTapMs < 320L) {
                                setBoostLock(!boostLocked)
                                lastBoostTapMs = 0L
                            } else {
                                lastBoostTapMs = now
                                Haptics.heavy(context, hapticsEnabled)
                            }
                        }
                        "brake", "top_b", "s" -> {
                            if (boostLocked) setBoostLock(false)
                            Haptics.click(context, hapticsEnabled)
                        }
                        "fire" -> {
                            fireDragPointerId = pid
                            fireLastX = x
                            fireLastY = y
                            fireOffsetX = 0f
                            fireOffsetY = 0f
                            Haptics.startFireLoop(context, hapticsEnabled)
                        }
                        "msl", "wt_bomb" -> Haptics.heavy(context, hapticsEnabled)
                        "flare", "wt_rkt" -> Haptics.doublePulse(context, hapticsEnabled)
                        else -> Haptics.click(context, hapticsEnabled)
                    }
                    emitControl(hit, true)
                } else if (activeProfileId == "wt_air" || (!trackpadRect.isEmpty && trackpadRect.contains(x, y))) {
                    // In WT AIR, ANY empty area on the entire screen acts as a seamless look/mouse surface!
                    if (trackpadPointers.isEmpty()) {
                        trackpadDownTime = System.currentTimeMillis()
                        trackpadMovedDist = 0f
                        maxTrackpadFingers = 1
                    } else {
                        maxTrackpadFingers = maxOf(maxTrackpadFingers, trackpadPointers.size + 1)
                    }
                    trackpadPointers[pid] = x to y
                    trackpadRightSide[pid] = x >= width * 0.5f
                }
            }

            MotionEvent.ACTION_MOVE -> {
                // Smooth thumb sliding between W<->S or A<->D domes + Hold-Drag FIRE to aim
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    if (pid == fireDragPointerId) {
                        val nx = event.getX(i)
                        val ny = event.getY(i)
                        val dx = nx - fireLastX
                        val dy = ny - fireLastY
                        fireLastX = nx
                        fireLastY = ny
                        fireOffsetX += dx
                        fireOffsetY += dy
                        if (hypot(dx, dy) > 0.25f) {
                            actionListener?.onMouseMove(dx * mouseSensitivity, dy * mouseSensitivity)
                        }
                        continue
                    }
                    val current = pointerControls[pid] ?: continue
                    if (current.isSlideGroup.isNotEmpty()) {
                        val hit = hitControl(event.getX(i), event.getY(i))
                        if (hit != null && hit.isSlideGroup == current.isSlideGroup && hit.id != current.id) {
                            emitControl(current, false)
                            pointerControls[pid] = hit
                            emitControl(hit, true)
                            Haptics.click(context, hapticsEnabled)
                        }
                    }
                }

                // Trackpad mouse look (normal laptop-style anywhere!) / 2-finger scroll = throttle
                if (trackpadPointers.size == 1) {
                    val entry = trackpadPointers.entries.first()
                    val pid = entry.key
                    val pIdx = event.findPointerIndex(pid)
                    if (pIdx >= 0) {
                        val nx = event.getX(pIdx)
                        val ny = event.getY(pIdx)
                        val dx = nx - entry.value.first
                        val dy = ny - entry.value.second
                        trackpadMovedDist += hypot(dx, dy)
                        trackpadPointers[pid] = nx to ny
                        if (hypot(dx, dy) > 0.2f) {
                            actionListener?.onMouseMove(dx * mouseSensitivity, dy * mouseSensitivity)
                        }
                    }
                } else if (trackpadPointers.size >= 2) {
                    var avgDy = 0f
                    var count = 0
                    for (pid in trackpadPointers.keys.toList()) {
                        val pIdx = event.findPointerIndex(pid)
                        if (pIdx >= 0) {
                            val nx = event.getX(pIdx)
                            val ny = event.getY(pIdx)
                            val old = trackpadPointers[pid]!!
                            val dy = ny - old.second
                            trackpadMovedDist += hypot(nx - old.first, dy)
                            avgDy += dy
                            count++
                            trackpadPointers[pid] = nx to ny
                        }
                    }
                    if (count > 0 && abs(avgDy / count) > 0.5f) {
                        actionListener?.onMouseScroll(-(avgDy / count) * 0.05f)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(idx)
                if (pid == fireDragPointerId) {
                    fireDragPointerId = MotionEvent.INVALID_POINTER_ID
                    fireOffsetX = 0f
                    fireOffsetY = 0f
                    Haptics.stopLoop(context)
                }
                if (pid == ejectPointerId) {
                    removeCallbacks(ejectRunnable)
                    ejectPointerId = MotionEvent.INVALID_POINTER_ID
                    val wasArmed = ejectArmed
                    ejectArmed = false
                    pointerControls.remove(pid)
                    if (wasArmed) {
                        val ej = controls.firstOrNull { it.id == "r2_y" }
                        if (ej != null) for (k in ej.keys) emitKeyCounted(k, false)
                        else emitKeyCounted("y", false)
                    }
                    invalidate()
                    return true
                }
                val released = pointerControls.remove(pid)
                if (released != null) {
                    emitControl(released, false)
                } else if (trackpadPointers.remove(pid) != null) {
                    trackpadRightSide.remove(pid)
                    if (trackpadPointers.isEmpty()) {
                        val dt = System.currentTimeMillis() - trackpadDownTime
                        if (dt < 220L && trackpadMovedDist < 22f) {
                            val btnName = if (maxTrackpadFingers >= 2) "right" else "left"
                            actionListener?.onMouseButton(btnName, true)
                            actionListener?.onMouseButton(btnName, false)
                            Haptics.click(context, hapticsEnabled)
                        }
                    }
                }
            }

            MotionEvent.ACTION_CANCEL -> resetAllTouches()
        }
        invalidate()
        return true
    }

    fun resetAllTouches() {
        Haptics.stopLoop(context)
        removeCallbacks(ejectRunnable)
        ejectPointerId = MotionEvent.INVALID_POINTER_ID
        ejectArmed = false
        boostLocked = false
        lastBoostTapMs = 0L
        trackpadPointers.clear()
        trackpadRightSide.clear()
        fireDragPointerId = MotionEvent.INVALID_POINTER_ID
        fireOffsetX = 0f
        fireOffsetY = 0f
        for (c in pointerControls.values) {
            if (c.kind == "profile" || c.kind == "gyro_toggle" || c.kind == "level_plane" || c.kind == "type" || c.kind == "boost_lock") continue
            emitControl(c, false)
        }
        pointerControls.clear()
        for (k in activeKeyCounts.keys.toList()) {
            actionListener?.onKey(k, false)
        }
        activeKeyCounts.clear()
        for (m in activeMouseCounts.keys.toList()) {
            actionListener?.onMouseButton(m, false)
        }
        activeMouseCounts.clear()
        invalidate()
    }
}
