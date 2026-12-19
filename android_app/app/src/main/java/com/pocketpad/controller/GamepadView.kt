package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Pure-black OLED 3D tactile Xbox-style dual-stick gamepad.
 */
class GamepadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onStateChanged: ((Protocol.GamepadState) -> Unit)? = null
    var hapticsEnabled: Boolean = true
    var stickDeadzone: Float = 0.08f
    var rightStickSensitivity: Float = 0.55f // Calmer default camera speed
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f

    fun refreshLayout() {
        if (width > 0 && height > 0) {
            layoutControls(width.toFloat(), height.toFloat())
            invalidate()
        }
    }

    private val state = Protocol.GamepadState()

    private data class ButtonZone(
        val id: String,
        val label: String,
        val mask: Int,
        val accent: Int,
        val isCircle: Boolean = true,
        val isFace: Boolean = false,
        val rect: RectF = RectF(),
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    )

    private data class TriggerZone(
        val id: String,
        val label: String,
        val isRight: Boolean,
        val rect: RectF = RectF(),
        var value: Float = 0f
    )

    private data class StickZone(
        val isRight: Boolean,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var baseRadius: Float = 0f,
        var knobRadius: Float = 0f,
        var dx: Float = 0f,
        var dy: Float = 0f,
        var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    )

    private val leftStick = StickZone(isRight = false)
    private val rightStick = StickZone(isRight = true)
    private val dpadRect = RectF()
    private var dpadPointerId = MotionEvent.INVALID_POINTER_ID
    private var dpadMask = 0

    private val triggers = listOf(
        TriggerZone("LT", "LT", isRight = false),
        TriggerZone("RT", "RT", isRight = true)
    )

    private val buttons = listOf(
        ButtonZone("LB", "LB", Protocol.BTN_LEFT_SHOULDER, Color.WHITE, isCircle = false),
        ButtonZone("RB", "RB", Protocol.BTN_RIGHT_SHOULDER, Color.WHITE, isCircle = false),
        ButtonZone("BACK", "VIEW", Protocol.BTN_BACK, Color.WHITE, isCircle = false),
        ButtonZone("GUIDE", "", Protocol.BTN_GUIDE, Color.parseColor("#4ADE80"), isCircle = true),
        ButtonZone("START", "MENU", Protocol.BTN_START, Color.WHITE, isCircle = false),
        ButtonZone("L3", "L3", Protocol.BTN_LEFT_THUMB, Color.WHITE, isCircle = true),
        ButtonZone("R3", "R3", Protocol.BTN_RIGHT_THUMB, Color.WHITE, isCircle = true),
        ButtonZone("A", "A", Protocol.BTN_A, Color.parseColor("#4ADE80"), isCircle = true, isFace = true),
        ButtonZone("B", "B", Protocol.BTN_B, Color.parseColor("#F87171"), isCircle = true, isFace = true),
        ButtonZone("X", "X", Protocol.BTN_X, Color.parseColor("#60A5FA"), isCircle = true, isFace = true),
        ButtonZone("Y", "Y", Protocol.BTN_Y, Color.parseColor("#FACC15"), isCircle = true, isFace = true)
    )

    private val pointerAssignments = HashMap<Int, String>()
    private val chevronPath = Path()
    private val dpadClipPath = Path()

    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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

    private val dp: Float get() = resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(w: Float, h: Float) {
        val padX = w * 0.038f
        val topY = h * 0.045f
        val trigW = w * 0.145f
        val trigH = h * 0.115f
        val bumpW = w * 0.125f
        val bumpH = h * 0.098f
        val gap = w * 0.014f

        triggers[0].rect.set(padX, topY, padX + trigW, topY + trigH)
        triggers[1].rect.set(w - padX - trigW, topY, w - padX, topY + trigH)

        findButton("LB").rect.set(
            padX + trigW + gap,
            topY + (trigH - bumpH) * 0.5f,
            padX + trigW + gap + bumpW,
            topY + (trigH + bumpH) * 0.5f
        )
        findButton("RB").rect.set(
            w - padX - trigW - gap - bumpW,
            topY + (trigH - bumpH) * 0.5f,
            w - padX - trigW - gap,
            topY + (trigH + bumpH) * 0.5f
        )

        val centerBtnW = w * 0.072f
        val centerBtnH = h * 0.078f
        val centerY = topY + trigH * 0.5f
        findButton("BACK").rect.set(
            w * 0.5f - centerBtnW * 1.9f,
            centerY - centerBtnH * 0.5f,
            w * 0.5f - centerBtnW * 0.9f,
            centerY + centerBtnH * 0.5f
        )
        findButton("GUIDE").apply {
            cx = w * 0.5f
            cy = centerY
            radius = centerBtnH * 0.60f
        }
        findButton("START").rect.set(
            w * 0.5f + centerBtnW * 0.9f,
            centerY - centerBtnH * 0.5f,
            w * 0.5f + centerBtnW * 1.9f,
            centerY + centerBtnH * 0.5f
        )

        val sc = controlScale.coerceIn(0.75f, 1.22f)
        val stickR = (min(w * 0.102f, h * 0.200f) * sc).coerceAtMost(min(w * 0.116f, h * 0.225f))
        leftStick.cx = w * 0.16f
        leftStick.cy = h * 0.45f
        leftStick.baseRadius = stickR
        leftStick.knobRadius = stickR * 0.49f

        rightStick.cx = w * 0.67f
        rightStick.cy = h * 0.74f
        rightStick.baseRadius = stickR
        rightStick.knobRadius = stickR * 0.49f

        val dpadSize = (min(w * 0.155f, h * 0.30f) * sc).coerceAtMost(min(w * 0.175f, h * 0.34f))
        val dpadCx = w * 0.305f
        val dpadCy = h * 0.72f
        dpadRect.set(
            dpadCx - dpadSize * 0.5f,
            dpadCy - dpadSize * 0.5f,
            dpadCx + dpadSize * 0.5f,
            dpadCy + dpadSize * 0.5f
        )

        val thumbBtnR = min(w, h) * 0.045f
        findButton("L3").apply {
            cx = leftStick.cx + stickR * 1.24f
            cy = leftStick.cy - stickR * 0.45f
            radius = thumbBtnR
        }
        findButton("R3").apply {
            cx = rightStick.cx - stickR * 1.24f
            cy = rightStick.cy - stickR * 0.45f
            radius = thumbBtnR
        }

        val abxyCx = w * 0.855f
        val abxyCy = h * 0.47f
        val spread = (min(w * 0.076f, h * 0.148f) * sc).coerceAtMost(min(w * 0.086f, h * 0.165f))
        val btnR = spread * 0.47f
        findButton("A").apply { cx = abxyCx; cy = abxyCy + spread; radius = btnR }
        findButton("B").apply { cx = abxyCx + spread; cy = abxyCy; radius = btnR }
        findButton("X").apply { cx = abxyCx - spread; cy = abxyCy; radius = btnR }
        findButton("Y").apply { cx = abxyCx; cy = abxyCy - spread; radius = btnR }
    }

    private fun findButton(id: String): ButtonZone = buttons.first { it.id == id }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        for (t in triggers) drawTrigger(canvas, t)

        drawStick(canvas, leftStick, "LS")
        drawStick(canvas, rightStick, "RS")
        drawDpad(canvas)

        // Subtle recessed ring under ABXY cluster
        val a = findButton("A")
        val y = findButton("Y")
        val clusterR = (a.cy - y.cy) * 0.5f + a.radius * 1.16f
        fillPaint.color = Color.parseColor("#08080A")
        canvas.drawCircle(a.cx, (a.cy + y.cy) * 0.5f, clusterR, fillPaint)
        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#1B1B1F")
        canvas.drawCircle(a.cx, (a.cy + y.cy) * 0.5f, clusterR, strokePaint)

        for (b in buttons) {
            val pressed = (state.btns and b.mask) != 0
            when {
                b.id == "GUIDE" -> drawGuideButton(canvas, b, pressed)
                b.isFace -> drawFaceButton(canvas, b, pressed)
                b.isCircle -> drawMiniCircleButton(canvas, b, pressed)
                else -> drawPillButton(canvas, b, pressed)
            }
        }
    }

    private fun drawTrigger(canvas: Canvas, t: TriggerZone) {
        val r = t.rect
        val rad = r.height() * 0.28f
        val active = t.value > 0.01f

        Ui3D.drawXboxSquare3D(canvas, r, rad, Color.WHITE, active, dp, fillPaint, strokePaint)

        if (active) {
            fillPaint.shader = LinearGradient(
                r.centerX(), r.bottom, r.centerX(), r.top,
                Color.argb((65 + t.value * 165).toInt(), 255, 255, 255),
                Color.argb(20, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
            val fillTop = r.bottom - r.height() * t.value
            canvas.save()
            canvas.clipRect(r.left, fillTop, r.right, r.bottom)
            canvas.drawRoundRect(r, rad, rad, fillPaint)
            canvas.restore()
            fillPaint.shader = null
        }

        textPaint.textSize = r.height() * 0.30f
        textPaint.letterSpacing = 0.09f
        textPaint.color = if (t.value > 0.5f) Color.BLACK else Color.parseColor("#E4E4E7")
        canvas.drawText(t.label, r.centerX(), r.centerY() + textPaint.textSize * 0.35f, textPaint)
        textPaint.letterSpacing = 0f
    }

    private fun drawPillButton(canvas: Canvas, b: ButtonZone, pressed: Boolean) {
        val r = b.rect
        val rad = r.height() * 0.28f
        val isSmall = b.id == "BACK" || b.id == "START"
        Ui3D.drawXboxSquare3D(canvas, r, rad, Color.WHITE, pressed, dp, fillPaint, strokePaint)

        textPaint.textSize = r.height() * (if (isSmall) 0.30f else 0.33f)
        textPaint.letterSpacing = 0.09f
        textPaint.color = if (pressed) Color.BLACK else Color.parseColor(if (isSmall) "#9A9AA2" else "#E4E4E7")
        canvas.drawText(b.label, r.centerX(), r.centerY() + textPaint.textSize * 0.35f + (if (pressed) 2f * dp else 0f), textPaint)
        textPaint.letterSpacing = 0f
    }

    private fun drawGuideButton(canvas: Canvas, b: ButtonZone, pressed: Boolean) {
        val h = b.radius * 0.94f
        val r = RectF(b.cx - h, b.cy - h, b.cx + h, b.cy + h)
        Ui3D.drawXboxSquare3D(canvas, r, h * 0.48f, Color.WHITE, pressed, dp, fillPaint, strokePaint)
        val arm = b.radius * 0.34f
        strokePaint.strokeWidth = 2.2f * dp
        strokePaint.color = if (pressed) Color.BLACK else Color.parseColor("#E4E4E7")
        canvas.drawLine(b.cx - arm, b.cy - arm, b.cx + arm, b.cy + arm, strokePaint)
        canvas.drawLine(b.cx + arm, b.cy - arm, b.cx - arm, b.cy + arm, strokePaint)
    }

    private fun drawMiniCircleButton(canvas: Canvas, b: ButtonZone, pressed: Boolean) {
        val h = b.radius * 0.94f
        val r = RectF(b.cx - h, b.cy - h, b.cx + h, b.cy + h)
        Ui3D.drawXboxSquare3D(canvas, r, h * 0.46f, Color.WHITE, pressed, dp, fillPaint, strokePaint)
        textPaint.textSize = b.radius * 0.56f
        textPaint.color = if (pressed) Color.BLACK else Color.parseColor("#8A8A93")
        canvas.drawText(b.label, b.cx, b.cy + textPaint.textSize * 0.35f, textPaint)
    }

    private fun drawFaceButton(canvas: Canvas, b: ButtonZone, pressed: Boolean) {
        val h = b.radius * 0.94f
        val r = RectF(b.cx - h, b.cy - h, b.cx + h, b.cy + h)
        Ui3D.drawXboxSquare3D(canvas, r, h * 0.48f, b.accent, pressed, dp, fillPaint, strokePaint)
        textPaint.textSize = (b.radius * 0.72f * iconScale).coerceIn(b.radius * 0.45f, b.radius * 0.90f)
        textPaint.color = if (pressed) Color.BLACK else b.accent
        canvas.drawText(b.label, b.cx, b.cy + textPaint.textSize * 0.35f, textPaint)
    }

    private fun drawStick(canvas: Canvas, stick: StickZone, label: String) {
        val active = stick.activePointerId != MotionEvent.INVALID_POINTER_ID

        // Deep matte recessed well
        surfacePaint.shader = RadialGradient(
            stick.cx, stick.cy, stick.baseRadius,
            Color.parseColor("#08080A"), Color.parseColor("#18181C"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(stick.cx, stick.cy, stick.baseRadius, surfacePaint)
        surfacePaint.shader = null

        if (active) {
            glowPaint.strokeWidth = 6f * dp
            glowPaint.color = Color.argb(46, 255, 255, 255)
            canvas.drawCircle(stick.cx, stick.cy, stick.baseRadius, glowPaint)
        }
        strokePaint.strokeWidth = (if (active) 1.5f else 1.2f) * dp
        strokePaint.color = if (active) Color.parseColor("#E4E4E7") else Color.parseColor("#2A2A30")
        canvas.drawCircle(stick.cx, stick.cy, stick.baseRadius, strokePaint)

        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#1D1D22")
        canvas.drawCircle(stick.cx, stick.cy, stick.baseRadius * 0.56f, strokePaint)

        // Cardinal tick marks
        val tOut = stick.baseRadius - 3f * dp
        val tIn = stick.baseRadius - 9f * dp
        strokePaint.color = Color.parseColor("#35353C")
        canvas.drawLine(stick.cx, stick.cy - tOut, stick.cx, stick.cy - tIn, strokePaint)
        canvas.drawLine(stick.cx, stick.cy + tOut, stick.cx, stick.cy + tIn, strokePaint)
        canvas.drawLine(stick.cx - tOut, stick.cy, stick.cx - tIn, stick.cy, strokePaint)
        canvas.drawLine(stick.cx + tOut, stick.cy, stick.cx + tIn, stick.cy, strokePaint)

        // Sculpted 3D thumb cap
        val travel = stick.baseRadius - stick.knobRadius * 0.50f
        val knobX = stick.cx + stick.dx * travel
        val knobY = stick.cy - stick.dy * travel

        Ui3D.drawDomeCircle(canvas, knobX, knobY, stick.knobRadius, Color.WHITE, false, dp, fillPaint, strokePaint, coloredIdleRim = false)

        // Inner knurled rubber grip ring
        strokePaint.strokeWidth = 1.1f * dp
        strokePaint.color = if (active) Color.parseColor("#71717A") else Color.parseColor("#2D2D34")
        canvas.drawCircle(knobX, knobY, stick.knobRadius * 0.68f, strokePaint)

        textPaint.textSize = stick.knobRadius * 0.36f
        textPaint.letterSpacing = 0.1f
        textPaint.color = if (active) Color.WHITE else Color.parseColor("#63636B")
        canvas.drawText(label, knobX, knobY + textPaint.textSize * 0.35f, textPaint)
        textPaint.letterSpacing = 0f
    }

    private fun drawDpad(canvas: Canvas) {
        val cx = dpadRect.centerX()
        val cy = dpadRect.centerY()
        val r = dpadRect.width() * 0.5f
        val arm = r * 0.35f
        val corner = 9f * dp

        fillPaint.color = Color.parseColor("#08080A")
        canvas.drawCircle(cx, cy, r * 1.05f, fillPaint)
        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#1B1B1F")
        canvas.drawCircle(cx, cy, r * 1.05f, strokePaint)

        // Drop shadow under cross
        dpadClipPath.reset()
        dpadClipPath.addRoundRect(cx - arm, dpadRect.top + 4f * dp, cx + arm, dpadRect.bottom + 4f * dp, corner, corner, Path.Direction.CW)
        dpadClipPath.addRoundRect(dpadRect.left, cy - arm + 4f * dp, dpadRect.right, cy + arm + 4f * dp, corner, corner, Path.Direction.CW)
        fillPaint.color = Color.parseColor("#040405")
        canvas.drawPath(dpadClipPath, fillPaint)

        // 3D cross body
        dpadClipPath.reset()
        dpadClipPath.addRoundRect(cx - arm, dpadRect.top, cx + arm, dpadRect.bottom, corner, corner, Path.Direction.CW)
        dpadClipPath.addRoundRect(dpadRect.left, cy - arm, dpadRect.right, cy + arm, corner, corner, Path.Direction.CW)
        fillPaint.shader = RadialGradient(
            cx - r * 0.2f, cy - r * 0.22f, r * 1.15f,
            Color.parseColor("#2A2A2F"), Color.parseColor("#101013"),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(dpadClipPath, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#35353C")
        canvas.drawRoundRect(cx - arm, dpadRect.top, cx + arm, dpadRect.bottom, corner, corner, strokePaint)
        canvas.drawRoundRect(dpadRect.left, cy - arm, dpadRect.right, cy + arm, corner, corner, strokePaint)
        fillPaint.color = Color.parseColor("#1B1B1F")
        canvas.drawRect(cx - arm + 1.5f * dp, cy - arm + 1.5f * dp, cx + arm - 1.5f * dp, cy + arm - 1.5f * dp, fillPaint)

        val dist = r * 0.65f
        val chev = arm * 0.30f
        drawChevron(canvas, cx, cy - dist, chev, 0f, (dpadMask and Protocol.BTN_DPAD_UP) != 0)
        drawChevron(canvas, cx, cy + dist, chev, 180f, (dpadMask and Protocol.BTN_DPAD_DOWN) != 0)
        drawChevron(canvas, cx - dist, cy, chev, -90f, (dpadMask and Protocol.BTN_DPAD_LEFT) != 0)
        drawChevron(canvas, cx + dist, cy, chev, 90f, (dpadMask and Protocol.BTN_DPAD_RIGHT) != 0)

        fillPaint.color = Color.parseColor("#0A0A0D")
        canvas.drawCircle(cx, cy, arm * 0.24f, fillPaint)
    }

    private fun drawChevron(canvas: Canvas, x: Float, y: Float, size: Float, rotationDeg: Float, active: Boolean) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotationDeg)
        chevronPath.reset()
        chevronPath.moveTo(-size, size * 0.45f)
        chevronPath.lineTo(0f, -size * 0.55f)
        chevronPath.lineTo(size, size * 0.45f)
        strokePaint.strokeWidth = (if (active) 2.6f else 1.9f) * dp
        strokePaint.color = if (active) Color.WHITE else Color.parseColor("#63636B")
        canvas.drawPath(chevronPath, strokePaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> assignPointer(event.getPointerId(idx), event.getX(idx), event.getY(idx))
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    updateMovedPointer(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> releasePointer(event.getPointerId(idx))
            MotionEvent.ACTION_CANCEL -> resetAllTouches()
        }
        recomputeStateAndEmit()
        invalidate()
        return true
    }

    private fun assignPointer(pid: Int, x: Float, y: Float) {
        if (leftStick.activePointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - leftStick.cx, y - leftStick.cy) <= leftStick.baseRadius * 1.45f
        ) {
            leftStick.activePointerId = pid
            updateStickFromPoint(leftStick, x, y)
            tickHaptic()
            return
        }
        if (rightStick.activePointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - rightStick.cx, y - rightStick.cy) <= rightStick.baseRadius * 1.45f
        ) {
            rightStick.activePointerId = pid
            updateStickFromPoint(rightStick, x, y)
            tickHaptic()
            return
        }
        if (dpadPointerId == MotionEvent.INVALID_POINTER_ID &&
            x >= dpadRect.left - 24f && x <= dpadRect.right + 24f &&
            y >= dpadRect.top - 24f && y <= dpadRect.bottom + 24f
        ) {
            dpadPointerId = pid
            updateDpadFromPoint(x, y)
            tickHaptic()
            return
        }
        for (t in triggers) {
            if (x >= t.rect.left - 12f && x <= t.rect.right + 12f &&
                y >= t.rect.top - 12f && y <= t.rect.bottom + 14f
            ) {
                pointerAssignments[pid] = "trig:${t.id}"
                updateTriggerFromPoint(t, y)
                tickHaptic()
                return
            }
        }
        findHitButton(x, y)?.let { hitBtn ->
            pointerAssignments[pid] = "btn:${hitBtn.id}"
            tickHaptic()
        }
    }

    private fun updateMovedPointer(pid: Int, x: Float, y: Float) {
        if (pid == leftStick.activePointerId) {
            updateStickFromPoint(leftStick, x, y)
            return
        }
        if (pid == rightStick.activePointerId) {
            updateStickFromPoint(rightStick, x, y)
            return
        }
        if (pid == dpadPointerId) {
            updateDpadFromPoint(x, y)
            return
        }
        val tag = pointerAssignments[pid] ?: return
        if (tag.startsWith("trig:")) {
            val id = tag.removePrefix("trig:")
            triggers.firstOrNull { it.id == id }?.let { updateTriggerFromPoint(it, y) }
        } else if (tag.startsWith("btn:")) {
            val currentId = tag.removePrefix("btn:")
            if (currentId in listOf("A", "B", "X", "Y")) {
                val hit = findHitButton(x, y)
                if (hit != null && hit.id in listOf("A", "B", "X", "Y") && hit.id != currentId) {
                    pointerAssignments[pid] = "btn:${hit.id}"
                    tickHaptic()
                }
            }
        }
    }

    private fun releasePointer(pid: Int) {
        if (pid == leftStick.activePointerId) {
            leftStick.activePointerId = MotionEvent.INVALID_POINTER_ID
            leftStick.dx = 0f
            leftStick.dy = 0f
            return
        }
        if (pid == rightStick.activePointerId) {
            rightStick.activePointerId = MotionEvent.INVALID_POINTER_ID
            rightStick.dx = 0f
            rightStick.dy = 0f
            return
        }
        if (pid == dpadPointerId) {
            dpadPointerId = MotionEvent.INVALID_POINTER_ID
            dpadMask = 0
            return
        }
        pointerAssignments.remove(pid)
    }

    fun resetAllTouches() {
        leftStick.activePointerId = MotionEvent.INVALID_POINTER_ID
        leftStick.dx = 0f
        leftStick.dy = 0f
        rightStick.activePointerId = MotionEvent.INVALID_POINTER_ID
        rightStick.dx = 0f
        rightStick.dy = 0f
        dpadPointerId = MotionEvent.INVALID_POINTER_ID
        dpadMask = 0
        pointerAssignments.clear()
        for (t in triggers) t.value = 0f
        recomputeStateAndEmit()
        invalidate()
    }

    private fun findHitButton(x: Float, y: Float): ButtonZone? {
        for (b in buttons) {
            if (b.isCircle) {
                if (hypot(x - b.cx, y - b.cy) <= b.radius * 1.18f) return b
            } else {
                if (x >= b.rect.left - 10f && x <= b.rect.right + 10f &&
                    y >= b.rect.top - 10f && y <= b.rect.bottom + 10f
                ) {
                    return b
                }
            }
        }
        return null
    }

    private fun updateStickFromPoint(stick: StickZone, x: Float, y: Float) {
        val rawDx = (x - stick.cx) / stick.baseRadius
        val rawDy = (stick.cy - y) / stick.baseRadius
        val mag = hypot(rawDx, rawDy)
        val dz = stickDeadzone.coerceIn(0.03f, 0.25f)
        if (mag < dz) {
            stick.dx = 0f
            stick.dy = 0f
        } else {
            val clampedMag = min(1f, mag)
            val linear = (clampedMag - dz) / (1f - dz)
            // Apply expo curve so small thumb movements give silky fine aiming/camera control
            val expo = if (stick.isRight) 0.65f else 0.38f
            val curved = (1f - expo) * linear + expo * linear * linear * linear
            val sens = if (stick.isRight) rightStickSensitivity.coerceIn(0.20f, 1.50f) else 1.0f
            val outMag = (curved * sens).coerceIn(0f, 1f)
            stick.dx = (rawDx / mag) * outMag
            stick.dy = (rawDy / mag) * outMag
        }
    }

    private fun updateDpadFromPoint(x: Float, y: Float) {
        val dx = x - dpadRect.centerX()
        val dy = y - dpadRect.centerY()
        val dead = dpadRect.width() * 0.12f
        if (hypot(dx, dy) < dead) {
            dpadMask = 0
            return
        }
        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        var mask = 0
        if (angle in -67.5..67.5) mask = mask or Protocol.BTN_DPAD_RIGHT
        if (angle >= 112.5 || angle <= -112.5) mask = mask or Protocol.BTN_DPAD_LEFT
        if (angle in 22.5..157.5) mask = mask or Protocol.BTN_DPAD_UP
        if (angle in -157.5..-22.5) mask = mask or Protocol.BTN_DPAD_DOWN
        dpadMask = mask
    }

    private fun updateTriggerFromPoint(trig: TriggerZone, y: Float) {
        val r = trig.rect
        val frac = ((y - r.top) / r.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
        trig.value = (0.35f + frac * 0.65f).coerceIn(0f, 1f)
    }

    private fun recomputeStateAndEmit() {
        var mask = dpadMask
        val activeTrigs = HashSet<String>()
        for (tag in pointerAssignments.values) {
            if (tag.startsWith("btn:")) {
                mask = mask or findButton(tag.removePrefix("btn:")).mask
            } else if (tag.startsWith("trig:")) {
                activeTrigs.add(tag.removePrefix("trig:"))
            }
        }
        for (t in triggers) {
            if (t.id !in activeTrigs) t.value = 0f
        }
        state.lx = leftStick.dx
        state.ly = leftStick.dy
        state.rx = rightStick.dx
        state.ry = rightStick.dy
        state.lt = triggers[0].value
        state.rt = triggers[1].value
        state.btns = mask
        onStateChanged?.invoke(state.copy())
    }

    private fun tickHaptic() {
        Haptics.click(context, hapticsEnabled)
    }
}
