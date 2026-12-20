package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Mobile-game style gravity-vector Flight Controller (OLED pure-black 3D UI).
 *
 * Uses the gravity/up vector from TYPE_GAME_ROTATION_VECTOR (drift-free, zero magnetometer jumps,
 * zero gyroscope-rate integration) with automatic fallback to TYPE_ACCELEROMETER.
 *
 * Landscape steering-wheel mapping:
 * - Tilt left/right    -> Roll  (aileron)  -> Left Stick X (-1..+1)
 * - Tilt forward/back  -> Pitch (elevator) -> Left Stick Y (-1..+1, +1 = nose UP / climb)
 * - Throttle + MAX 100% -> Right Trigger (0..1)
 * - Airbrake           -> Left Trigger (0..1)
 */
class FlightView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), SensorEventListener {

    data class TiltConfig(
        val rangeDeg: Float = 25.0f,       // ±25° maps to -1.0..+1.0 (sensitivity)
        val deadzoneDeg: Float = 3.0f,     // |angle| < 3° outputs exact 0.0
        val smoothingAlpha: Float = 0.35f, // EMA smoothing factor (higher = faster, lower = smoother)
        val invertPitch: Boolean = false,
        val invertRoll: Boolean = false
    )

    data class Telemetry(
        val rawPitchDeg: Float = 0f,
        val rawRollDeg: Float = 0f,
        val neutralPitchDeg: Float = 0f,
        val neutralRollDeg: Float = 0f,
        val calPitchDeg: Float = 0f,
        val calRollDeg: Float = 0f,
        val outPitch: Float = 0f,
        val outRoll: Float = 0f
    )

    var onStateChanged: ((Protocol.GamepadState) -> Unit)? = null
    var onKeyEvent: ((String, Boolean) -> Unit)? = null
    var onAimDrag: ((Float, Float) -> Unit)? = null // Hold-and-drag FIRE to aim camera / crosshair
    var onThrottleScroll: ((Float) -> Unit)? = null // War Thunder Mouse-Wheel Throttle axis (never triggers RT guns!)
    var onRequestDebugDialog: (() -> Unit)? = null
    var onTelemetryUpdated: ((Telemetry) -> Unit)? = null
    var wtMode: Boolean = true // true = 100% pure Xbox One / XInput for War Thunder (zero SendInput clash!), false = Viper/SIM
    var onWtModeChanged: ((Boolean) -> Unit)? = null

    private var firePointerId = MotionEvent.INVALID_POINTER_ID
    private var fireLastX = 0f
    private var fireLastY = 0f
    private var fireDragDx = 0f
    private var fireDragDy = 0f
    private var fireAimSensitivity = 1.6f

    // Interactive Horizon Yoke (touch/drag center circle to steer LX/LY with spring-to-center!)
    private var pfdPointerId = MotionEvent.INVALID_POINTER_ID
    private var pfdStickX = 0f
    private var pfdStickY = 0f

    // Dual-side empty-canvas Aim & Counter-Balance (WT MODE: Left +dx/+dy, Right -dx/-dy!)
    private val aimPointers = LinkedHashMap<Int, Pair<Float, Float>>()
    private val aimRightSide = HashMap<Int, Boolean>()

    var hapticsEnabled: Boolean = true
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f
    var tiltConfig: TiltConfig = TiltConfig()
        set(value) {
            field = value
            if (hasGravitySample) {
                processGravitySample(lastUx, lastUy, lastUz)
            }
        }

    // Backwards-compatible setter (maps legacy 1.0x..2.5x multiplier to tilt range)
    var gyroSensitivity: Float
        get() = (25.0f / tiltConfig.rangeDeg).coerceIn(0.4f, 3.0f)
        set(value) {
            val mappedRange = (25.0f / value.coerceIn(0.5f, 2.5f)).coerceIn(10f, 50f)
            tiltConfig = tiltConfig.copy(rangeDeg = mappedRange)
        }

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    // Primary: TYPE_GAME_ROTATION_VECTOR (gives clean gravity vector without linear-accel noise or mag jumps)
    private val gameRotVector = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    // Fallback: raw TYPE_ACCELEROMETER gravity vector
    private val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var sensorsActive = false
    private var usingGameRot = false
    private var accelAlive = false
    private var lastSensorUiMs = 0L

    // Latest normalized sky-pointing gravity vector in landscape screen coordinates
    private val rotMatrix = FloatArray(9)
    private var lastUx = 0f
    private var lastUy = 1f
    private var lastUz = 0f
    private var hasGravitySample = false

    // Raw accelerometer gravity LPF (only used when TYPE_GAME_ROTATION_VECTOR is absent)
    private var accelLpX = 0f
    private var accelLpY = 0f
    private var accelLpZ = 0f
    private var accelLpInit = false

    // Calibration (neutral zero posture)
    private var neutralPitchDeg = 0f
    private var neutralRollDeg = 0f
    private var isCalibrated = false
    private var needsAutoCalibrate = true
    private var settleSamples = 0

    // Built-in AI Instructor stabilizer (War Thunder-style wing auto-leveler & spike/spin limiter)
    var instructorEnabled: Boolean = true
    private var prevInstPitch = 0f
    private var prevInstRoll = 0f

    // Adaptive 1€ Filter smoothing + zero-drift deadzone
    private val pitchFilter = OneEuroFilter(minCutoff = 1.4f, beta = 3.2f)
    private val rollFilter = OneEuroFilter(minCutoff = 1.4f, beta = 3.2f)
    private var outPitch = 0f
    private var outRoll = 0f
    private var telemetry = Telemetry()
    val currentTelemetry: Telemetry get() = telemetry

    private var throttle = 0f
    private var lastThrottleSent = 0f
    private var lastThrottleDetent = 0

    private val state = Protocol.GamepadState()

    private val throttleTrack = RectF()
    private val maxThrottleRect = RectF()
    private var throttlePointerId = MotionEvent.INVALID_POINTER_ID

    private val airbrakeRect = RectF()
    private var airbrakePointerId = MotionEvent.INVALID_POINTER_ID
    private var airbrakeActive = false

    private val calibrateRect = RectF()
    private val debugRect = RectF()
    private val wtModeRect = RectF()
    private val trackRect = RectF()
    private var trackPointerId = MotionEvent.INVALID_POINTER_ID
    private var trackActive = false
    private var pfdCx = 0f
    private var pfdCy = 0f
    private var pfdR = 0f
    private val pfdClip = Path()

    private data class FlightBtn(
        val id: String,
        val label: String,
        val icon: String,
        val mask: Int,
        val accent: Int,
        val isDome: Boolean,
        val rect: RectF = RectF(),
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    )

    private val buttons = listOf(
        FlightBtn("FIRE", "FIRE", "target", Protocol.BTN_A, Color.parseColor("#FF2A2A"), isDome = true),
        FlightBtn("MSL", "MSL", "missile", Protocol.BTN_B, Color.parseColor("#FB923C"), isDome = true),
        FlightBtn("GEAR", "GEAR", "gear", Protocol.BTN_LEFT_THUMB, Color.parseColor("#65E828"), isDome = true),
        FlightBtn("VIEW", "CAM", "eye", Protocol.BTN_Y, Color.parseColor("#1E90FF"), isDome = true),
        FlightBtn("SALUTE", "SALUTE • I", "", 0, Color.parseColor("#38BDF8"), isDome = false),
        FlightBtn("LAUNCH", "LAUNCH • T", "", 0, Color.parseColor("#FB923C"), isDome = false),
        FlightBtn("FLAP", "FLAPS", "", Protocol.BTN_LEFT_SHOULDER, Color.WHITE, isDome = false),
        FlightBtn("BACK", "MAP", "", Protocol.BTN_BACK, Color.WHITE, isDome = false),
        FlightBtn("START", "PAUSE", "pause", Protocol.BTN_START, Color.WHITE, isDome = false)
    )
    private val pointerButtons = HashMap<Int, String>()
    private val activeFlightKeys = HashSet<String>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4D4D8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val subPaint = Ui3D.makeSubTextPaint()
    private val dp: Float get() = resources.displayMetrics.density

    private fun currentDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        }
    }

    fun startSensors() {
        if (sensorsActive) return
        if (gameRotVector != null) {
            sm.registerListener(this, gameRotVector, SensorManager.SENSOR_DELAY_GAME)
            usingGameRot = true
        } else {
            usingGameRot = false
        }
        // Always register accelerometer for status indicator & fallback if game rotation vector absent
        accelSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        sensorsActive = true
        needsAutoCalibrate = true
        settleSamples = 0
        isCalibrated = false
        outPitch = 0f
        outRoll = 0f
        pitchFilter.reset(0f)
        rollFilter.reset(0f)
        accelLpInit = false
    }

    fun stopSensors() {
        if (!sensorsActive) return
        sm.unregisterListener(this)
        sensorsActive = false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopSensors()
    }

    /** Auto-calibrate when phone connects to PC or enters FLY mode. */
    fun autoCalibrate() {
        if (hasGravitySample) {
            val (rawP, rawR) = computeAnglesDeg(lastUx, lastUy, lastUz)
            neutralPitchDeg = rawP
            neutralRollDeg = rawR
            isCalibrated = true
            needsAutoCalibrate = false
            outPitch = 0f
            outRoll = 0f
            pitchFilter.reset(0f)
            rollFilter.reset(0f)
            processGravitySample(lastUx, lastUy, lastUz)
        } else {
            needsAutoCalibrate = true
            settleSamples = 0
        }
    }

    /** Manual Calibrate / Set Neutral button. */
    fun calibrateZero() {
        autoCalibrate()
        Haptics.doublePulse(context, hapticsEnabled)
    }

    fun resetAllTouches() {
        Haptics.stopLoop(context)
        throttlePointerId = MotionEvent.INVALID_POINTER_ID
        airbrakePointerId = MotionEvent.INVALID_POINTER_ID
        firePointerId = MotionEvent.INVALID_POINTER_ID
        pfdPointerId = MotionEvent.INVALID_POINTER_ID
        pfdStickX = 0f
        pfdStickY = 0f
        trackPointerId = MotionEvent.INVALID_POINTER_ID
        trackActive = false
        aimPointers.clear()
        aimRightSide.clear()
        fireDragDx = 0f
        fireDragDy = 0f
        airbrakeActive = false
        pointerButtons.clear()
        emitState()
        invalidate()
    }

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
        val sc = controlScale.coerceIn(0.75f, 1.25f)
        val padX = w * 0.036f
        val topY = h * 0.05f

        val thrW = (w * 0.11f * sc).coerceIn(w * 0.08f, w * 0.145f)
        val brakeH = h * 0.115f
        val maxH = h * 0.105f
        val gap = h * 0.024f
        maxThrottleRect.set(padX, topY, padX + thrW, topY + maxH)
        airbrakeRect.set(padX, h - padX * 0.65f - brakeH, padX + thrW, h - padX * 0.65f)
        throttleTrack.set(padX, maxThrottleRect.bottom + gap, padX + thrW, airbrakeRect.top - gap)

        pfdCx = w * 0.42f
        pfdCy = h * 0.46f
        pfdR = (min(w * 0.155f, h * 0.252f) * sc).coerceAtMost(min(w * 0.175f, h * 0.270f))

        val pillW = w * 0.118f
        val pillH = h * 0.102f
        val pillY = h - padX * 0.65f - pillH
        val pillGap = w * 0.012f
        val totalPillsW = pillW * 3f + pillGap * 2f
        val px0 = pfdCx - totalPillsW * 0.5f
        wtModeRect.set(px0, pillY, px0 + pillW, pillY + pillH)
        calibrateRect.set(px0 + pillW + pillGap, pillY, px0 + pillW * 2f + pillGap, pillY + pillH)
        debugRect.set(px0 + (pillW + pillGap) * 2f, pillY, px0 + totalPillsW, pillY + pillH)

        // Left-thumb TRACK button (pure Xbox LT = Tracking Camera: Enemy!)
        val trkW = (w * 0.098f).coerceIn(dp * 68f, dp * 96f)
        val trkH = (h * 0.118f).coerceIn(dp * 40f, dp * 54f)
        trackRect.set(
            pfdCx - pfdR * 1.16f - dp * 14f - trkW,
            pfdCy - trkH * 0.5f,
            pfdCx - pfdR * 1.16f - dp * 14f,
            pfdCy + trkH * 0.5f
        )

        val uW = w * 0.080f
        val uH = h * 0.092f
        val uGap = w * 0.008f
        val rEdge = w - padX
        findBtn("START").rect.set(rEdge - uW, topY, rEdge, topY + uH)
        findBtn("BACK").rect.set(rEdge - uW * 2f - uGap, topY, rEdge - uW - uGap, topY + uH)
        findBtn("FLAP").rect.set(rEdge - uW * 3f - uGap * 2f, topY, rEdge - uW * 2f - uGap * 2f, topY + uH)
        findBtn("LAUNCH").rect.set(rEdge - uW * 4.0f - uGap * 3f, topY, rEdge - uW * 3f - uGap * 3f, topY + uH)
        findBtn("SALUTE").rect.set(rEdge - uW * 5.15f - uGap * 4f, topY, rEdge - uW * 4.0f - uGap * 4f, topY + uH)

        val btnR = (min(w * 0.068f, h * 0.132f) * sc).coerceAtMost(min(w * 0.082f, h * 0.155f))
        val clusterCx = w * 0.80f
        val clusterCy = h * 0.58f
        val spX = btnR * 2.52f
        val spY = btnR * 2.38f

        // Boosted primary FIRE dome
        findBtn("FIRE").apply { cx = clusterCx - spX * 0.5f; cy = clusterCy - spY * 0.5f; radius = btnR * 1.12f }
        findBtn("MSL").apply { cx = clusterCx + spX * 0.5f; cy = clusterCy - spY * 0.5f; radius = btnR }
        findBtn("GEAR").apply { cx = clusterCx - spX * 0.5f; cy = clusterCy + spY * 0.5f; radius = btnR }
        findBtn("VIEW").apply { cx = clusterCx + spX * 0.5f; cy = clusterCy + spY * 0.5f; radius = btnR }
    }

    private fun findBtn(id: String): FlightBtn = buttons.first { it.id == id }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        drawThrottleLever(canvas)
        drawAirbrake(canvas)
        drawArtificialHorizon(canvas)
        drawSensorBadges(canvas)
        drawCompactTelemetry(canvas)

        // Live laptop-style mouse trackpad touch glow rings
        if (wtMode && aimPointers.isNotEmpty()) {
            for ((_, pt) in aimPointers) {
                fillPaint.color = Color.argb(36, 146, 224, 0)
                canvas.drawCircle(pt.first, pt.second, 22f * dp, fillPaint)
                strokePaint.strokeWidth = 1.4f * dp
                strokePaint.color = Color.argb(180, 146, 224, 0)
                canvas.drawCircle(pt.first, pt.second, 22f * dp, strokePaint)
            }
        }

        if (wtMode) {
            val trkCol = Color.parseColor("#FACC15")
            Ui3D.drawXboxSquare3D(canvas, trackRect, trackRect.height() * 0.28f, trkCol, trackActive, dp, fillPaint, strokePaint)
            drawIconAndText(canvas, trackRect, "target", "TRACK", if (trackActive) Color.BLACK else trkCol)
        }

        val wtCol = if (wtMode) Color.parseColor("#92E000") else Color.parseColor("#94A3B8")
        Ui3D.drawXboxSquare3D(canvas, wtModeRect, wtModeRect.height() * 0.28f, wtCol, wtMode, dp, fillPaint, strokePaint)
        drawIconAndText(canvas, wtModeRect, "plane", if (wtMode) "WT XBOX" else "VIPER", if (wtMode) Color.BLACK else wtCol)

        Ui3D.drawXboxSquare3D(canvas, calibrateRect, calibrateRect.height() * 0.28f, Color.WHITE, false, dp, fillPaint, strokePaint)
        drawIconAndText(canvas, calibrateRect, "reset", "CALIBRATE", Color.WHITE)

        Ui3D.drawXboxSquare3D(canvas, debugRect, debugRect.height() * 0.28f, Color.parseColor("#38BDF8"), false, dp, fillPaint, strokePaint)
        drawIconAndText(canvas, debugRect, "settings", "TILT DEBUG", Color.parseColor("#38BDF8"))

        val activeIds = pointerButtons.values.toHashSet()
        for (b in buttons) {
            val pressed = b.id in activeIds
            if (b.isDome) {
                val half = b.radius * 0.94f
                val sqRect = RectF(b.cx - half, b.cy - half, b.cx + half, b.cy + half)
                Ui3D.drawXboxSquare3D(canvas, sqRect, half * 0.48f, b.accent, pressed, dp, fillPaint, strokePaint)
                val maxIcon = b.radius * 0.62f
                val iSize = (b.radius * 0.50f * iconScale).coerceAtMost(maxIcon)
                val tint = if (pressed) Color.BLACK else b.accent
                Ui3D.drawIcon(canvas, b.icon, b.cx, b.cy - b.radius * 0.22f, iSize, tint, iconPaint)
                textPaint.textSize = b.radius * 0.27f
                textPaint.letterSpacing = 0.08f
                textPaint.color = if (pressed) Color.BLACK else Color.WHITE
                val lblText = if (wtMode && b.id == "MSL") "BOMB" else b.label
                canvas.drawText(lblText, b.cx, b.cy + b.radius * 0.52f, textPaint)
                textPaint.letterSpacing = 0f

                // Hold-and-drag aim halo feedback around FIRE button
                if (b.id == "FIRE" && pressed) {
                    val ox = fireDragDx.coerceIn(-b.radius * 0.55f, b.radius * 0.55f)
                    val oy = fireDragDy.coerceIn(-b.radius * 0.55f, b.radius * 0.55f)
                    strokePaint.strokeWidth = 1.6f * dp
                    strokePaint.color = Color.argb(145, 248, 113, 113)
                    canvas.drawRoundRect(
                        b.cx - half * 1.18f, b.cy - half * 1.18f,
                        b.cx + half * 1.18f, b.cy + half * 1.18f,
                        half * 0.56f, half * 0.56f, strokePaint
                    )
                    if (hypot(ox, oy) > 4f * dp) {
                        fillPaint.color = Color.argb(180, 255, 255, 255)
                        canvas.drawCircle(b.cx + ox, b.cy + oy, 4.5f * dp, fillPaint)
                    }
                }
            } else {
                Ui3D.drawXboxSquare3D(canvas, b.rect, b.rect.height() * 0.28f, b.accent, pressed, dp, fillPaint, strokePaint)
                val tint = if (pressed) Color.BLACK else if (b.accent == Color.WHITE) Color.parseColor("#E4E4E7") else b.accent
                val pillLbl = when {
                    wtMode && b.id == "FLAP" -> "ROCKET"
                    wtMode && b.id == "SALUTE" -> "ZOOM • X"
                    wtMode && b.id == "LAUNCH" -> "RLOAD"
                    else -> b.label
                }
                drawIconAndText(canvas, b.rect, b.icon, pillLbl, tint)
            }
        }
    }

    private fun drawCompactTelemetry(canvas: Canvas) {
        val t = telemetry
        val y = pfdCy + pfdR * 1.24f
        val text = String.format(
            "RAW P%+5.1f° R%+5.1f°  |  CAL P%+5.1f° R%+5.1f°  |  OUT P%+4.2f R%+4.2f",
            t.rawPitchDeg, t.rawRollDeg,
            t.calPitchDeg, t.calRollDeg,
            t.outPitch, t.outRoll
        )
        monoPaint.textSize = 8.4f * dp
        monoPaint.color = if (t.outPitch == 0f && t.outRoll == 0f) {
            Color.parseColor("#4ADE80")
        } else {
            Color.parseColor("#E4E4E7")
        }
        canvas.drawText(text, pfdCx, y, monoPaint)
    }

    private fun drawIconAndText(canvas: Canvas, r: RectF, icon: String, label: String, tint: Int) {
        if (icon.isNotEmpty()) {
            val maxIcon = min(r.height() * 0.44f, r.width() * 0.18f)
            val iSize = (r.height() * 0.34f * iconScale).coerceAtMost(maxIcon)
            Ui3D.drawIcon(canvas, icon, r.left + iSize * 1.05f, r.centerY(), iSize, tint, iconPaint)
            textPaint.textSize = min(r.height() * 0.25f, r.width() * 0.12f)
            textPaint.letterSpacing = 0.05f
            textPaint.color = tint
            canvas.drawText(label, r.centerX() + iSize * 0.42f, r.centerY() + textPaint.textSize * 0.35f, textPaint)
        } else {
            textPaint.textSize = min(r.height() * 0.27f, r.width() * 0.17f)
            textPaint.letterSpacing = 0.06f
            textPaint.color = tint
            canvas.drawText(label, r.centerX(), r.centerY() + textPaint.textSize * 0.35f, textPaint)
        }
        textPaint.letterSpacing = 0f
    }

    private fun drawThrottleLever(canvas: Canvas) {
        // 1-tap MAX 100% Throttle button
        val isMax = throttle >= 0.99f
        Ui3D.drawXboxSquare3D(
            canvas, maxThrottleRect, 14f * dp, Color.parseColor("#FB923C"),
            isMax, dp, fillPaint, strokePaint
        )
        textPaint.textSize = min(maxThrottleRect.width() * 0.17f, 12f * dp)
        textPaint.letterSpacing = 0.06f
        textPaint.color = if (isMax) Color.BLACK else Color.parseColor("#FB923C")
        canvas.drawText("MAX 100%", maxThrottleRect.centerX(), maxThrottleRect.centerY() + textPaint.textSize * 0.35f, textPaint)
        textPaint.letterSpacing = 0f

        val r = throttleTrack
        val rad = 18f * dp
        Ui3D.drawKeycap3D(canvas, r, rad, Color.WHITE, false, dp, fillPaint, strokePaint, highlighted = true)

        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#2A2A32")
        for (i in 1..7) {
            val ty = r.top + r.height() * (i / 8f)
            canvas.drawLine(r.left + 12f * dp, ty, r.right - 12f * dp, ty, strokePaint)
        }

        if (throttle > 0.01f) {
            val fillColor = if (throttle > 0.80f) Color.parseColor("#FB923C") else Color.parseColor("#4ADE80")
            val fillTop = r.bottom - r.height() * throttle
            fillPaint.shader = LinearGradient(
                r.centerX(), r.bottom, r.centerX(), fillTop,
                Color.argb(190, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)),
                Color.argb(90, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)),
                Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.clipRect(r.left + 3f * dp, fillTop, r.right - 3f * dp, r.bottom - 3f * dp)
            canvas.drawRoundRect(r, rad, rad, fillPaint)
            canvas.restore()
            fillPaint.shader = null
        }

        val handleH = 18f * dp
        val handleY = (r.bottom - handleH * 0.5f - (r.height() - handleH) * throttle)
            .coerceIn(r.top + handleH * 0.5f, r.bottom - handleH * 0.5f)
        val handleRect = RectF(r.left - 4f * dp, handleY - handleH * 0.5f, r.right + 4f * dp, handleY + handleH * 0.5f)
        Ui3D.drawKeycap3D(canvas, handleRect, 8f * dp, Color.WHITE, false, dp, fillPaint, strokePaint, highlighted = true)
        strokePaint.strokeWidth = 2f * dp
        strokePaint.color = Color.WHITE
        canvas.drawLine(handleRect.left + 14f * dp, handleY, handleRect.right - 14f * dp, handleY, strokePaint)

        textPaint.textSize = min(r.width() * 0.24f, 15f * dp)
        textPaint.color = Color.WHITE
        canvas.drawText("${(throttle * 100).toInt()}%", r.centerX(), r.top + 22f * dp, textPaint)
        subPaint.textSize = 9f * dp
        subPaint.color = Color.parseColor("#737373")
        canvas.drawText("THR", r.centerX(), r.top + 34f * dp, subPaint)
    }

    private fun drawAirbrake(canvas: Canvas) {
        val r = airbrakeRect
        Ui3D.drawKeycap3D(
            canvas, r, 14f * dp, Color.parseColor("#F87171"),
            airbrakeActive, dp, fillPaint, strokePaint, highlighted = true
        )
        textPaint.textSize = min(r.width() * 0.17f, 12f * dp)
        textPaint.letterSpacing = 0.06f
        textPaint.color = if (airbrakeActive) Color.BLACK else Color.parseColor("#F87171")
        canvas.drawText("BRAKE", r.centerX(), r.centerY() + textPaint.textSize * 0.35f, textPaint)
        textPaint.letterSpacing = 0f
    }

    private fun drawArtificialHorizon(canvas: Canvas) {
        fillPaint.color = Color.parseColor("#0A0A0D")
        canvas.drawCircle(pfdCx, pfdCy, pfdR * 1.10f, fillPaint)

        strokePaint.strokeWidth = 1.4f * dp
        for (deg in -60..60 step 15) {
            val rad = Math.toRadians((deg - 90).toDouble())
            val inner = pfdR * 1.01f
            val outer = pfdR * (if (deg % 30 == 0) 1.09f else 1.05f)
            strokePaint.color = if (deg == 0) Color.WHITE else Color.parseColor("#3F3F46")
            canvas.drawLine(
                pfdCx + (Math.cos(rad) * inner).toFloat(),
                pfdCy + (Math.sin(rad) * inner).toFloat(),
                pfdCx + (Math.cos(rad) * outer).toFloat(),
                pfdCy + (Math.sin(rad) * outer).toFloat(),
                strokePaint
            )
        }

        // Reflect exact final joystick output on the horizon so visual feedback matches plane motion 1:1
        pfdClip.reset()
        pfdClip.addCircle(pfdCx, pfdCy, pfdR, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(pfdClip)

        canvas.translate(pfdCx, pfdCy)
        canvas.rotate(-outRoll * 45f)
        val pitchOffsetY = outPitch * pfdR * 0.65f // +outPitch (climb) pushes horizon down (more sky)

        fillPaint.color = Color.parseColor("#0B1628")
        canvas.drawRect(-pfdR * 2f, -pfdR * 2f + pitchOffsetY, pfdR * 2f, pitchOffsetY, fillPaint)
        fillPaint.color = Color.parseColor("#18120B")
        canvas.drawRect(-pfdR * 2f, pitchOffsetY, pfdR * 2f, pfdR * 2f + pitchOffsetY, fillPaint)

        strokePaint.strokeWidth = 1.8f * dp
        strokePaint.color = Color.parseColor("#F4F4F5")
        canvas.drawLine(-pfdR * 1.5f, pitchOffsetY, pfdR * 1.5f, pitchOffsetY, strokePaint)

        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.argb(120, 255, 255, 255)
        for (step in -2..2) {
            if (step == 0) continue
            val ly = pitchOffsetY + step * pfdR * 0.22f
            val halfW = if (abs(step) == 1) pfdR * 0.22f else pfdR * 0.34f
            canvas.drawLine(-halfW, ly, halfW, ly, strokePaint)
        }
        canvas.restore()

        strokePaint.strokeWidth = 2.2f * dp
        strokePaint.color = Color.parseColor("#FACC15")
        canvas.drawLine(pfdCx - pfdR * 0.30f, pfdCy, pfdCx - pfdR * 0.10f, pfdCy, strokePaint)
        canvas.drawLine(pfdCx + pfdR * 0.10f, pfdCy, pfdCx + pfdR * 0.30f, pfdCy, strokePaint)
        fillPaint.color = Color.parseColor("#FACC15")
        canvas.drawCircle(pfdCx, pfdCy, 3.2f * dp, fillPaint)

        strokePaint.strokeWidth = 1.5f * dp
        strokePaint.color = if (pfdPointerId != MotionEvent.INVALID_POINTER_ID) Color.parseColor("#92E000") else Color.parseColor("#32323A")
        canvas.drawCircle(pfdCx, pfdCy, pfdR, strokePaint)

        // Live touch-yoke dot when steering directly on the Artificial Horizon circle
        if (pfdPointerId != MotionEvent.INVALID_POINTER_ID) {
            val kx = pfdCx + pfdStickX * pfdR * 0.65f
            val ky = pfdCy + pfdStickY * pfdR * 0.65f
            fillPaint.color = Color.argb(65, 146, 224, 0)
            canvas.drawCircle(kx, ky, 16f * dp, fillPaint)
            fillPaint.color = Color.parseColor("#92E000")
            canvas.drawCircle(kx, ky, 5.5f * dp, fillPaint)
        }
    }

    private fun drawSensorBadges(canvas: Canvas) {
        val baseX = pfdCx - pfdR * 0.96f
        val y = pfdCy - pfdR * 1.22f
        val spacing = pfdR * 0.64f
        drawSensorDot(canvas, baseX, y, "GRAV", usingGameRot || accelAlive)
        drawSensorDot(canvas, baseX + spacing, y, "ACC", accelAlive)
        drawSensorDot(canvas, baseX + spacing * 2f, y, "CAL", isCalibrated)
        drawSensorDot(canvas, baseX + spacing * 3f, y, "INST", instructorEnabled)
    }

    private fun drawSensorDot(canvas: Canvas, x: Float, y: Float, label: String, active: Boolean) {
        fillPaint.color = if (active) Color.parseColor("#22C55E") else Color.parseColor("#3F3F46")
        canvas.drawCircle(x - 18f * dp, y - 3f * dp, 3f * dp, fillPaint)
        subPaint.textSize = 9f * dp
        subPaint.color = if (active) Color.parseColor("#D4D4D8") else Color.parseColor("#52525B")
        canvas.drawText(label, x + 2f * dp, y, subPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                when {
                    maxThrottleRect.contains(x, y) -> {
                        throttle = 1.0f
                        lastThrottleSent = 1.0f
                        lastThrottleDetent = 10
                        Haptics.heavy(context, hapticsEnabled)
                    }
                    throttleTrack.contains(x, y) -> {
                        throttlePointerId = pid
                        updateThrottle(y)
                        Haptics.click(context, hapticsEnabled)
                    }
                    airbrakeRect.contains(x, y) -> {
                        airbrakePointerId = pid
                        airbrakeActive = true
                        Haptics.click(context, hapticsEnabled)
                    }
                    wtModeRect.contains(x, y) -> {
                        wtMode = !wtMode
                        lastThrottleSent = throttle
                        onWtModeChanged?.invoke(wtMode)
                        Haptics.doublePulse(context, hapticsEnabled)
                        emitState()
                        invalidate()
                        return true
                    }
                    wtMode && trackRect.contains(x, y) -> {
                        trackPointerId = pid
                        trackActive = true
                        Haptics.heavy(context, hapticsEnabled)
                        emitState()
                        invalidate()
                        return true
                    }
                    calibrateRect.contains(x, y) -> {
                        calibrateZero()
                    }
                    debugRect.contains(x, y) -> {
                        Haptics.click(context, hapticsEnabled)
                        onRequestDebugDialog?.invoke()
                    }
                    else -> {
                        val hit = buttons.firstOrNull { b ->
                            if (b.isDome) hypot(x - b.cx, y - b.cy) <= b.radius * 1.18f
                            else b.rect.contains(x, y)
                        }
                        if (hit != null) {
                            pointerButtons[pid] = hit.id
                            if (hit.id == "FIRE") {
                                firePointerId = pid
                                fireLastX = x
                                fireLastY = y
                                fireDragDx = 0f
                                fireDragDy = 0f
                                Haptics.startFireLoop(context, hapticsEnabled)
                            } else {
                                Haptics.click(context, hapticsEnabled)
                            }
                        } else if (pfdPointerId == MotionEvent.INVALID_POINTER_ID && hypot(x - pfdCx, y - pfdCy) <= pfdR * 1.05f) {
                            // Touch directly inside the Artificial Horizon circle = draggable spring-to-center flight yoke!
                            pfdPointerId = pid
                            pfdStickX = ((x - pfdCx) / (pfdR * 0.72f)).coerceIn(-1f, 1f)
                            pfdStickY = ((y - pfdCy) / (pfdR * 0.72f)).coerceIn(-1f, 1f)
                            Haptics.click(context, hapticsEnabled)
                        } else if (wtMode) {
                            // Empty canvas on Left (+AIM) or Right (−COUNTER BALANCE) steers/aims smoothly!
                            aimPointers[pid] = x to y
                            aimRightSide[pid] = x >= width * 0.5f
                        }
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                var aimSumDx = 0f
                var aimSumDy = 0f
                var aimMoved = false
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    if (pid == throttlePointerId) {
                        updateThrottle(event.getY(i))
                    } else if (pid == pfdPointerId) {
                        val nx = event.getX(i)
                        val ny = event.getY(i)
                        pfdStickX = ((nx - pfdCx) / (pfdR * 0.72f)).coerceIn(-1f, 1f)
                        pfdStickY = ((ny - pfdCy) / (pfdR * 0.72f)).coerceIn(-1f, 1f)
                    } else if (pid in aimPointers) {
                        val old = aimPointers[pid] ?: continue
                        val nx = event.getX(i)
                        val ny = event.getY(i)
                        val dx = nx - old.first
                        val dy = ny - old.second
                        aimPointers[pid] = nx to ny
                        aimSumDx += dx
                        aimSumDy += dy
                        aimMoved = true
                    } else if (pid == firePointerId) {
                        val nx = event.getX(i)
                        val ny = event.getY(i)
                        val dx = nx - fireLastX
                        val dy = ny - fireLastY
                        fireLastX = nx
                        fireLastY = ny
                        fireDragDx += dx
                        fireDragDy += dy
                        // Pure XInput in WT XBOX (no SendInput mouse clash); Viper/SIM mirrors mouse drag!
                        if (!wtMode && hypot(dx, dy) > 0.25f) {
                            onAimDrag?.invoke(dx * fireAimSensitivity, dy * fireAimSensitivity)
                        }
                    }
                }
                if (!wtMode && aimMoved && hypot(aimSumDx, aimSumDy) > 0.2f) {
                    onAimDrag?.invoke(aimSumDx * fireAimSensitivity, aimSumDy * fireAimSensitivity)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(idx)
                when (pid) {
                    throttlePointerId -> throttlePointerId = MotionEvent.INVALID_POINTER_ID
                    airbrakePointerId -> {
                        airbrakePointerId = MotionEvent.INVALID_POINTER_ID
                        airbrakeActive = false
                    }
                    trackPointerId -> {
                        trackPointerId = MotionEvent.INVALID_POINTER_ID
                        trackActive = false
                    }
                    pfdPointerId -> {
                        pfdPointerId = MotionEvent.INVALID_POINTER_ID
                        pfdStickX = 0f
                        pfdStickY = 0f
                    }
                    firePointerId -> {
                        firePointerId = MotionEvent.INVALID_POINTER_ID
                        fireDragDx = 0f
                        fireDragDy = 0f
                        pointerButtons.remove(pid)
                        Haptics.stopLoop(context)
                    }
                    else -> {
                        pointerButtons.remove(pid)
                        aimPointers.remove(pid)
                        aimRightSide.remove(pid)
                    }
                }
            }

            MotionEvent.ACTION_CANCEL -> resetAllTouches()
        }
        emitState()
        invalidate()
        return true
    }

    private fun updateThrottle(y: Float) {
        val raw = ((throttleTrack.bottom - y) / throttleTrack.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
        throttle = if (raw < 0.04f) 0f else if (raw > 0.96f) 1f else raw
        if (wtMode) {
            // Pure Xbox mode: never emit SendInput scroll events
            lastThrottleSent = throttle
        }
        val detent = (throttle * 10f).toInt()
        if (detent != lastThrottleDetent) {
            lastThrottleDetent = detent
            Haptics.detent(context, hapticsEnabled)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                // Row 2 of rotation matrix is the exact world-UP (gravity-opposing) vector in device coords.
                // Zero Euler gimbal lock, zero magnetometer jumps, zero gyro-rate integration!
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                handleDeviceUpVector(rotMatrix[6], rotMatrix[7], rotMatrix[8])
            }
            Sensor.TYPE_ACCELEROMETER -> {
                accelAlive = true
                if (usingGameRot) return
                // Fallback: low-pass filtered gravity vector from raw accelerometer
                if (!accelLpInit) {
                    accelLpX = event.values[0]
                    accelLpY = event.values[1]
                    accelLpZ = event.values[2]
                    accelLpInit = true
                } else {
                    val gAlpha = 0.25f
                    accelLpX += gAlpha * (event.values[0] - accelLpX)
                    accelLpY += gAlpha * (event.values[1] - accelLpY)
                    accelLpZ += gAlpha * (event.values[2] - accelLpZ)
                }
                handleDeviceUpVector(accelLpX, accelLpY, accelLpZ)
            }
        }
    }

    private fun handleDeviceUpVector(rawX: Float, rawY: Float, rawZ: Float) {
        val norm = sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ)
        if (norm < 1e-4f) return

        // Transform hardware portrait coords -> landscape screen coords (+X right, +Y top, +Z toward face)
        val rotation = currentDisplayRotation()
        val gx = rawX / norm
        val gy = rawY / norm
        val gz = rawZ / norm

        val ux: Float
        val uy: Float
        val uz = gz
        when (rotation) {
            Surface.ROTATION_270 -> { // Camera on right
                ux = gy
                uy = -gx
            }
            Surface.ROTATION_180 -> {
                ux = -gx
                uy = -gy
            }
            Surface.ROTATION_0 -> {
                ux = gx
                uy = gy
            }
            else -> { // Surface.ROTATION_90 (standard landscape, camera on left)
                ux = -gy
                uy = gx
            }
        }

        lastUx = ux
        lastUy = uy
        lastUz = uz
        hasGravitySample = true

        if (needsAutoCalibrate) {
            settleSamples++
            if (settleSamples >= 4) {
                val (rawP, rawR) = computeAnglesDeg(ux, uy, uz)
                neutralPitchDeg = rawP
                neutralRollDeg = rawR
                isCalibrated = true
                needsAutoCalibrate = false
            } else {
                return
            }
        }

        processGravitySample(ux, uy, uz)
    }

    /**
     * Gravity-vector tilt angles in landscape steering-wheel frame:
     * - Pitch (forward/back): atan2(uz, uy)  -> + = top tilted back toward face (climb), - = forward (dive)
     * - Roll  (left/right):  -asin(ux)       -> + = clockwise / right edge down, - = left edge down
     * Neither formula hits Euler gimbal lock or flips 180° past flat!
     */
    private fun computeAnglesDeg(ux: Float, uy: Float, uz: Float): Pair<Float, Float> {
        val pitchDeg = Math.toDegrees(atan2(uz.toDouble(), uy.toDouble())).toFloat()
        val rollDeg = -Math.toDegrees(asin(ux.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        return pitchDeg to rollDeg
    }

    private fun processGravitySample(ux: Float, uy: Float, uz: Float) {
        val (rawP, rawR) = computeAnglesDeg(ux, uy, uz)
        var calP = wrap180(rawP - neutralPitchDeg)
        var calR = wrap180(rawR - neutralRollDeg)

        val cfg = tiltConfig
        if (cfg.invertPitch) calP = -calP
        if (cfg.invertRoll) calR = -calR

        val targetP = mapAngleToAxis(calP, cfg.deadzoneDeg, cfg.rangeDeg)
        val targetR = mapAngleToAxis(calR, cfg.deadzoneDeg, cfg.rangeDeg)

        // Map user Smoothing slider (alpha 0.10..1.00) -> adaptive 1€ Filter responsiveness
        val alpha = cfg.smoothingAlpha.coerceIn(0.10f, 1.0f)
        val minCut = 0.5f + alpha * 4.5f   // 0.95 Hz (ultra-steady) .. 5.0 Hz (crisp)
        val betaVal = 1.2f + alpha * 6.0f  // dynamic fast-flick acceleration boost
        pitchFilter.minCutoff = minCut
        pitchFilter.beta = betaVal
        rollFilter.minCutoff = minCut
        rollFilter.beta = betaVal

        val nowNs = System.nanoTime()
        var nextPitch = adaptiveSmoothWithSnap(pitchFilter, outPitch, targetP, nowNs)
        var nextRoll = adaptiveSmoothWithSnap(rollFilter, outRoll, targetR, nowNs)

        // Built-in AI Instructor stabilizer (inspired by War Thunder's Virtual Instructor):
        // - Soft wing auto-level inside gentle cruise band (prevents drift/roll wobble)
        // - Slew-rate limiter prevents violent hand-twitch snaps or accidental flat spins
        // - Slight expo curve near center gives sniper-smooth micro-aim accuracy
        if (instructorEnabled) {
            nextPitch = applyInstructor(nextPitch, prevInstPitch)
            nextRoll = applyInstructor(nextRoll, prevInstRoll)
        }
        prevInstPitch = nextPitch
        prevInstRoll = nextRoll
        outPitch = nextPitch
        outRoll = nextRoll

        telemetry = Telemetry(
            rawPitchDeg = rawP,
            rawRollDeg = rawR,
            neutralPitchDeg = neutralPitchDeg,
            neutralRollDeg = neutralRollDeg,
            calPitchDeg = calP,
            calRollDeg = calR,
            outPitch = outPitch,
            outRoll = outRoll
        )

        emitState()

        val now = System.currentTimeMillis()
        if (now - lastSensorUiMs >= 16L) {
            lastSensorUiMs = now
            onTelemetryUpdated?.invoke(telemetry)
            invalidate()
        }
    }

    /** Virtual Instructor stabilizer: expo micro-aim curve + slew-rate clamp + gentle auto-level. */
    private fun applyInstructor(raw: Float, prev: Float): Float {
        // Gentle cruise auto-level snap near neutral
        val a = abs(raw)
        if (a < 0.06f) {
            val leveled = prev * 0.60f
            return if (abs(leveled) < 0.015f) 0f else leveled
        }
        // Soft expo curve (calm near center, crisp full authority at edges)
        val sign = if (raw >= 0f) 1f else -1f
        val shaped = sign * (0.42f * a + 0.58f * a * a)
        // Slew-rate limiter (blocks twitch spikes while keeping dogfight turns snappy)
        val maxStep = 0.22f
        return (prev + (shaped - prev).coerceIn(-maxStep, maxStep)).coerceIn(-1f, 1f)
    }

    /** Deadzone -> linear map of ±rangeDeg to -1.0..+1.0 (clamped). */
    private fun mapAngleToAxis(angleDeg: Float, deadzoneDeg: Float, rangeDeg: Float): Float {
        val dz = deadzoneDeg.coerceIn(0f, 12f)
        val range = rangeDeg.coerceIn(dz + 5f, 60f)
        val a = abs(angleDeg)
        if (a < dz) return 0f
        val norm = ((a - dz) / (range - dz)).coerceIn(0f, 1f)
        return if (angleDeg >= 0f) norm else -norm
    }

    /** Adaptive 1€ Filter with immediate exact-zero auto-leveling inside the deadzone. */
    private fun adaptiveSmoothWithSnap(filter: OneEuroFilter, prev: Float, target: Float, nowNs: Long): Float {
        if (target == 0f) {
            val decayed = prev * 0.45f
            if (abs(decayed) < 0.025f) {
                filter.reset(0f)
                return 0f
            }
            return filter.filter(0f, nowNs).coerceIn(-1f, 1f).let { if (abs(it) < 0.025f) { filter.reset(0f); 0f } else it }
        }
        return filter.filter(target, nowNs).coerceIn(-1f, 1f)
    }

    private fun wrap180(delta: Float): Float {
        var d = delta
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        return d
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun emitState() {
        var mask = 0
        val desiredKeys = HashSet<String>()
        var wtFirePressed = false
        for (id in pointerButtons.values) {
            if (wtMode) {
                // 100% PURE Xbox One / XInput pipeline (ZERO SendInput keys/mouse fighting War Thunder!):
                // LS X = Roll (tilt), LS Y = Throttle (0%=-1, 50%=0, 100%=+1; BRAKE=-1)
                // RS   = Pitch/Aim (Horizon circle drag OR FIRE drag)
                // RT   = Guns (FIRE), LT = Track Enemy (TRACK)
                // RB   = Bomb, LB = Rocket, D-Pad Up = Gear, Y = View, X = Zoom, B = Map, R3 = Reload, Menu = Pause
                when (id) {
                    "FIRE" -> wtFirePressed = true
                    "MSL" -> mask = mask or Protocol.BTN_RIGHT_SHOULDER
                    "FLAP" -> mask = mask or Protocol.BTN_LEFT_SHOULDER
                    "GEAR" -> mask = mask or Protocol.BTN_DPAD_UP
                    "VIEW" -> mask = mask or Protocol.BTN_Y
                    "BACK" -> mask = mask or Protocol.BTN_B
                    "SALUTE" -> mask = mask or Protocol.BTN_X
                    "LAUNCH" -> mask = mask or Protocol.BTN_RIGHT_THUMB
                    "START" -> mask = mask or Protocol.BTN_START
                    else -> mask = mask or findBtn(id).mask
                }
            } else {
                mask = mask or findBtn(id).mask
                when (id) {
                    "SALUTE" -> desiredKeys.add("i")
                    "LAUNCH" -> desiredKeys.add("t")
                }
            }
        }
        // Only send keyboard events in Viper/SIM mode — WT XBOX stays 100% pure XInput!
        if (!wtMode) {
            for (k in desiredKeys - activeFlightKeys) onKeyEvent?.invoke(k, true)
            for (k in activeFlightKeys - desiredKeys) onKeyEvent?.invoke(k, false)
            activeFlightKeys.clear()
            activeFlightKeys.addAll(desiredKeys)
        } else if (activeFlightKeys.isNotEmpty()) {
            for (k in activeFlightKeys) onKeyEvent?.invoke(k, false)
            activeFlightKeys.clear()
        }

        if (wtMode) {
            // Pure Xbox One War Thunder mapping (matches user's exact Xbox diagram!)
            state.lx = outRoll.coerceIn(-1f, 1f)
            state.ly = if (airbrakeActive) -1f else ((throttle * 2f) - 1f).coerceIn(-1f, 1f)
            if (pfdPointerId != MotionEvent.INVALID_POINTER_ID) {
                state.rx = pfdStickX.coerceIn(-1f, 1f)
                state.ry = (-pfdStickY).coerceIn(-1f, 1f)
            } else if (firePointerId != MotionEvent.INVALID_POINTER_ID) {
                state.rx = (fireDragDx / (pfdR * 0.75f)).coerceIn(-1f, 1f)
                state.ry = (-fireDragDy / (pfdR * 0.75f)).coerceIn(-1f, 1f)
            } else {
                state.rx = 0f
                state.ry = (-outPitch).coerceIn(-1f, 1f)
            }
            state.lt = if (trackActive) 1f else 0f
            state.rt = if (wtFirePressed) 1f else 0f
        } else {
            // Classic Viper 11 / Flight Sim mapping
            if (pfdPointerId != MotionEvent.INVALID_POINTER_ID) {
                state.lx = pfdStickX.coerceIn(-1f, 1f)
                state.ly = (-pfdStickY).coerceIn(-1f, 1f)
            } else {
                state.lx = outRoll.coerceIn(-1f, 1f)
                state.ly = outPitch.coerceIn(-1f, 1f)
            }
            if (firePointerId != MotionEvent.INVALID_POINTER_ID) {
                state.rx = (fireDragDx / (pfdR * 0.75f)).coerceIn(-1f, 1f)
                state.ry = (-fireDragDy / (pfdR * 0.75f)).coerceIn(-1f, 1f)
            } else {
                state.rx = 0f
                state.ry = 0f
            }
            state.lt = if (airbrakeActive) 1f else 0f
            state.rt = throttle
        }
        state.btns = mask
        onStateChanged?.invoke(state.copy())
    }
}
