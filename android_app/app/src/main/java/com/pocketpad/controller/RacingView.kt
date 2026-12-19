package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Pure-black OLED 3D Gyro Racing Wheel with sculpted hub & metallic pedals.
 */
class RacingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), SensorEventListener {

    var onStateChanged: ((Protocol.GamepadState) -> Unit)? = null
    var hapticsEnabled: Boolean = true
    var gyroSensitivity: Float = 1.35f
    private var steerDeadzoneDeg: Float = 4.0f
    private val steerFilter = OneEuroFilter(minCutoff = 1.4f, beta = 3.5f)
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f

    fun refreshLayout() {
        if (width > 0 && height > 0) {
            layoutControls(width.toFloat(), height.toFloat())
            invalidate()
        }
    }

    private var lastW = 0f
    private var lastH = 0f

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var sensorsActive = false
    private var zeroOffsetDeg = 0f
    private var rawTiltDeg = 0f
    private var steerNorm = 0f

    private val state = Protocol.GamepadState()

    private val brakeRect = RectF()
    private val gasRect = RectF()
    private val recenterRect = RectF()
    private val arcRect = RectF()
    private var wheelCx = 0f
    private var wheelCy = 0f
    private var wheelR = 0f

    private data class ActionButton(
        val id: String,
        val label: String,
        val icon: String,
        val mask: Int,
        val accent: Int,
        val rect: RectF = RectF()
    )

    private val buttons = listOf(
        ActionButton("LB", "GEAR −", "", Protocol.BTN_LEFT_SHOULDER, Color.WHITE),
        ActionButton("RB", "GEAR +", "", Protocol.BTN_RIGHT_SHOULDER, Color.WHITE),
        ActionButton("A", "HBRAKE", "", Protocol.BTN_A, Color.parseColor("#F87171")),
        ActionButton("Y", "NITRO", "flame", Protocol.BTN_Y, Color.parseColor("#FACC15")),
        ActionButton("START", "PAUSE", "pause", Protocol.BTN_START, Color.WHITE)
    )

    private var brakeValue = 0f
    private var gasValue = 0f
    private val pointerMap = HashMap<Int, String>()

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

    private val dp: Float get() = resources.displayMetrics.density

    fun startSensors() {
        if (sensorsActive || rotSensor == null) return
        sensorManager.registerListener(this, rotSensor, SensorManager.SENSOR_DELAY_GAME)
        sensorsActive = true
    }

    fun stopSensors() {
        if (!sensorsActive) return
        sensorManager.unregisterListener(this)
        sensorsActive = false
    }

    fun resetAllTouches() {
        pointerMap.clear()
        brakeValue = 0f
        gasValue = 0f
        emitState()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(wf: Float, hf: Float) {
        lastW = wf
        lastH = hf
        val sc = controlScale.coerceIn(0.75f, 1.22f)
        val pad = min(wf, hf) * 0.045f

        val pedalW = (wf * 0.175f * sc).coerceIn(wf * 0.135f, wf * 0.21f)
        val gearH = hf * 0.125f
        val pedalTop = pad + gearH + pad * 0.7f
        val pedalBottom = hf - pad

        buttons[0].rect.set(pad, pad, pad + pedalW, pad + gearH)
        buttons[1].rect.set(wf - pad - pedalW, pad, wf - pad, pad + gearH)

        brakeRect.set(pad, pedalTop, pad + pedalW, pedalBottom)
        gasRect.set(wf - pad - pedalW, pedalTop, wf - pad, pedalBottom)

        wheelCx = wf * 0.5f
        wheelCy = hf * 0.50f
        wheelR = (min(wf * 0.15f, hf * 0.26f) * sc).coerceAtMost(min(wf * 0.175f, hf * 0.295f))
        arcRect.set(wheelCx - wheelR, wheelCy - wheelR, wheelCx + wheelR, wheelCy + wheelR)

        val subW = wf * 0.13f
        val subH = hf * 0.115f
        val bottomY = hf - pad - subH
        val gap = wf * 0.015f

        buttons[2].rect.set(wf * 0.5f - subW * 1.5f - gap, bottomY, wf * 0.5f - subW * 0.5f - gap, bottomY + subH)
        recenterRect.set(wf * 0.5f - subW * 0.5f, bottomY, wf * 0.5f + subW * 0.5f, bottomY + subH)
        buttons[3].rect.set(wf * 0.5f + subW * 0.5f + gap, bottomY, wf * 0.5f + subW * 1.5f + gap, bottomY + subH)
        buttons[4].rect.set(wf * 0.5f - subW * 0.48f, pad, wf * 0.5f + subW * 0.48f, pad + hf * 0.085f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        drawPedal(canvas, brakeRect, brakeValue, Color.parseColor("#F87171"), "BRAKE", "LT")
        drawPedal(canvas, gasRect, gasValue, Color.parseColor("#4ADE80"), "GAS", "RT")

        // 3D Steering Gauge Housing
        fillPaint.color = Color.parseColor("#08080A")
        canvas.drawCircle(wheelCx, wheelCy, wheelR * 1.12f, fillPaint)

        strokePaint.strokeWidth = 7f * dp
        strokePaint.color = Color.parseColor("#1D1D22")
        canvas.drawCircle(wheelCx, wheelCy, wheelR, strokePaint)

        if (abs(steerNorm) > 0.01f) {
            strokePaint.strokeWidth = 7f * dp
            strokePaint.color = Color.WHITE
            canvas.drawArc(arcRect, -90f, steerNorm * 110f, false, strokePaint)
        }

        // Rotated 3D steering spoke & top center marker
        canvas.save()
        canvas.rotate(steerNorm * 58f, wheelCx, wheelCy)
        strokePaint.strokeWidth = 3.2f * dp
        strokePaint.color = Color.parseColor("#32323A")
        canvas.drawLine(wheelCx - wheelR * 0.80f, wheelCy, wheelCx + wheelR * 0.80f, wheelCy, strokePaint)
        canvas.drawLine(wheelCx, wheelCy + wheelR * 0.36f, wheelCx, wheelCy + wheelR * 0.80f, strokePaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(wheelCx, wheelCy - wheelR, 4.5f * dp, fillPaint)
        canvas.restore()

        // 3D Dome Center Hub
        Ui3D.drawDomeCircle(canvas, wheelCx, wheelCy, wheelR * 0.44f, Color.WHITE, false, dp, fillPaint, strokePaint, coloredIdleRim = false)

        val degVal = (steerNorm * 90f).toInt()
        textPaint.textSize = wheelR * 0.30f
        textPaint.color = Color.WHITE
        canvas.drawText("${degVal}°", wheelCx, wheelCy + textPaint.textSize * 0.25f, textPaint)

        textPaint.textSize = wheelR * 0.12f
        textPaint.letterSpacing = 0.14f
        textPaint.color = Color.parseColor("#737373")
        canvas.drawText("STEER", wheelCx, wheelCy + wheelR * 0.25f, textPaint)
        textPaint.letterSpacing = 0f

        drawPill(canvas, recenterRect, "ZERO", "reset", Color.WHITE, false, subtleText = true)
        for (b in buttons) {
            val pressed = (state.btns and b.mask) != 0
            drawPill(canvas, b.rect, b.label, b.icon, b.accent, pressed, subtleText = b.id == "START")
        }
    }

    private fun drawPill(
        canvas: Canvas,
        rect: RectF,
        label: String,
        icon: String,
        accent: Int,
        pressed: Boolean,
        subtleText: Boolean = false
    ) {
        val rad = rect.height() * 0.28f
        Ui3D.drawXboxSquare3D(canvas, rect, rad, accent, pressed, dp, fillPaint, strokePaint)
        val tint = when {
            pressed -> Color.BLACK
            accent != Color.WHITE -> accent
            subtleText -> Color.parseColor("#A1A1AA")
            else -> Color.parseColor("#E5E5E5")
        }
        val yOff = if (pressed) 2f * dp else 0f
        if (icon.isNotEmpty()) {
            val maxIcon = min(rect.height() * 0.48f, rect.width() * 0.20f)
            val iconSize = (min(rect.height() * 0.38f, 15f * dp) * iconScale).coerceAtMost(maxIcon)
            Ui3D.drawIcon(canvas, icon, rect.centerX() - rect.width() * 0.28f, rect.centerY() + yOff, iconSize, tint, iconPaint)
            textPaint.textSize = rect.height() * 0.29f
            textPaint.letterSpacing = 0.08f
            textPaint.color = tint
            canvas.drawText(label, rect.centerX() + iconSize * 0.55f, rect.centerY() + textPaint.textSize * 0.35f + yOff, textPaint)
        } else {
            textPaint.textSize = rect.height() * 0.30f
            textPaint.letterSpacing = 0.09f
            textPaint.color = tint
            canvas.drawText(label, rect.centerX(), rect.centerY() + textPaint.textSize * 0.35f + yOff, textPaint)
        }
        textPaint.letterSpacing = 0f
    }

    private fun drawPedal(
        canvas: Canvas,
        rect: RectF,
        value: Float,
        accent: Int,
        label: String,
        subLabel: String
    ) {
        val rad = 20f * dp
        val active = value > 0.01f

        Ui3D.drawXboxSquare3D(canvas, rect, rad, accent, active, dp, fillPaint, strokePaint)

        // Metallic horizontal tread ridges
        strokePaint.strokeWidth = 1.2f * dp
        strokePaint.color = Color.parseColor("#232329")
        val steps = 8
        for (i in 1 until steps) {
            val ly = rect.top + rect.height() * (i.toFloat() / steps)
            canvas.drawLine(rect.left + 16f * dp, ly, rect.right - 16f * dp, ly, strokePaint)
        }

        if (active) {
            fillPaint.shader = LinearGradient(
                rect.centerX(), rect.bottom, rect.centerX(), rect.top,
                Color.argb((75 + value * 165).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.argb(30, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Shader.TileMode.CLAMP
            )
            val top = rect.bottom - rect.height() * value
            canvas.save()
            canvas.clipRect(rect.left, top, rect.right, rect.bottom)
            canvas.drawRoundRect(rect, rad, rad, fillPaint)
            canvas.restore()
            fillPaint.shader = null
        }

        textPaint.textSize = rect.width() * 0.14f
        textPaint.letterSpacing = 0.12f
        textPaint.color = if (value > 0.58f) Color.BLACK else Color.WHITE
        canvas.drawText(label, rect.centerX(), rect.centerY() - 2f * dp, textPaint)
        textPaint.letterSpacing = 0f

        textPaint.textSize = rect.width() * 0.12f
        textPaint.color = if (value > 0.58f) Color.parseColor("#171717") else Color.parseColor("#737373")
        canvas.drawText(
            if (active) "${(value * 100).toInt()}%" else subLabel,
            rect.centerX(),
            rect.centerY() + textPaint.textSize * 1.55f,
            textPaint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (recenterRect.contains(x, y)) {
                    zeroOffsetDeg = rawTiltDeg
                    steerNorm = 0f
                    tickHaptic()
                } else if (brakeRect.contains(x, y)) {
                    pointerMap[pid] = "BRAKE"
                    brakeValue = pedalFromY(brakeRect, y)
                    tickHaptic()
                } else if (gasRect.contains(x, y)) {
                    pointerMap[pid] = "GAS"
                    gasValue = pedalFromY(gasRect, y)
                    tickHaptic()
                } else {
                    buttons.firstOrNull { it.rect.contains(x, y) }?.let {
                        pointerMap[pid] = "BTN:${it.id}"
                        tickHaptic()
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val tag = pointerMap[pid] ?: continue
                    val y = event.getY(i)
                    if (tag == "BRAKE") brakeValue = pedalFromY(brakeRect, y)
                    else if (tag == "GAS") gasValue = pedalFromY(gasRect, y)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> pointerMap.remove(event.getPointerId(idx))
            MotionEvent.ACTION_CANCEL -> pointerMap.clear()
        }
        if ("BRAKE" !in pointerMap.values) brakeValue = 0f
        if ("GAS" !in pointerMap.values) gasValue = 0f
        emitState()
        invalidate()
        return true
    }

    private fun pedalFromY(rect: RectF, y: Float): Float {
        val frac = ((rect.bottom - y) / rect.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
        return (0.35f + frac * 0.65f).coerceIn(0f, 1f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        }

        // Gimbal-lock-free gravity-vector steering (identical to Monect PC Remote Race mode!)
        val gRawX: Float
        val gRawY: Float
        val gRawZ: Float
        if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            val rotMatrix = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            gRawX = rotMatrix[6]
            gRawY = rotMatrix[7]
            gRawZ = rotMatrix[8]
        } else {
            gRawX = event.values[0]
            gRawY = event.values[1]
            gRawZ = event.values[2]
        }

        val gScreenX = if (rotation == Surface.ROTATION_270) gRawY else -gRawY
        val gScreenY = if (rotation == Surface.ROTATION_270) -gRawX else gRawX
        val deg = -Math.toDegrees(
            kotlin.math.atan2(gScreenX.toDouble(), hypot(gScreenY.toDouble(), gRawZ.toDouble()))
        ).toFloat()

        rawTiltDeg = deg
        val delta = deg - zeroOffsetDeg
        val adjusted = if (abs(delta) < steerDeadzoneDeg) {
            0f
        } else {
            val sign = if (delta >= 0f) 1f else -1f
            val mag = (abs(delta) - steerDeadzoneDeg) / (50f / gyroSensitivity)
            (sign * mag).coerceIn(-1f, 1f)
        }
        val smooth = if (adjusted == 0f) {
            steerFilter.reset(0f)
            0f
        } else {
            steerFilter.filter(adjusted).coerceIn(-1f, 1f)
        }
        if (abs(smooth - steerNorm) > 0.004f) {
            steerNorm = smooth
            emitState()
            invalidate()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun emitState() {
        var mask = 0
        for (tag in pointerMap.values) {
            if (tag.startsWith("BTN:")) {
                val id = tag.removePrefix("BTN:")
                mask = mask or (buttons.firstOrNull { it.id == id }?.mask ?: 0)
            }
        }
        state.lx = steerNorm
        state.lt = brakeValue
        state.rt = gasValue
        state.btns = mask
        onStateChanged?.invoke(state.copy())
    }

    private fun tickHaptic() {
        Haptics.click(context, hapticsEnabled)
    }
}
