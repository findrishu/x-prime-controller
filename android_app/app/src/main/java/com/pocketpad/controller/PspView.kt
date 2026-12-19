package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-black OLED PPSSPP-style controller layout.
 * Mirrors the classic portable wireframe ergonomics:
 * - Top: Trapezoid L / R bumpers, [▷] Turbo/Fast-Forward toggle (Tab), SELECT, START
 * - Left: Stippled Left Analog Stick (LS) + 4-way pointed pentagon D-Pad (diagonal slide)
 * - Right: Stippled Right Analog Stick (RS) + PlayStation △ / ○ / ✕ / □ diamond buttons
 */
class PspView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onStateChanged: ((Protocol.GamepadState) -> Unit)? = null
    var onKeyEvent: ((key: String, down: Boolean) -> Unit)? = null
    var hapticsEnabled: Boolean = true
    var stickDeadzone: Float = 0.08f
    var rightStickSensitivity: Float = 0.55f
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f

    fun refreshLayout() {
        if (width > 0 && height > 0) {
            layoutControls(width.toFloat(), height.toFloat())
            invalidate()
        }
    }

    private val state = Protocol.GamepadState()

    private data class RectBtn(
        val id: String,
        val label: String,
        val mask: Int,
        val rect: RectF = RectF(),
        val isTrapezoidLeft: Boolean = false,
        val isTrapezoidRight: Boolean = false,
        val isTurbo: Boolean = false
    )

    private data class FaceBtn(
        val id: String,
        val mask: Int,
        val accent: Int,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    )

    private data class DpadArm(
        val id: String,
        val mask: Int,
        val dir: Int, // 0=UP, 1=RIGHT, 2=DOWN, 3=LEFT
        var cx: Float = 0f,
        var cy: Float = 0f,
        var length: Float = 0f,
        var width: Float = 0f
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

    private val topButtons = listOf(
        RectBtn("L", "L", Protocol.BTN_LEFT_SHOULDER, isTrapezoidLeft = true),
        RectBtn("TURBO", "", 0, isTurbo = true),
        RectBtn("SELECT", "SELECT", Protocol.BTN_BACK),
        RectBtn("START", "START", Protocol.BTN_START),
        RectBtn("R", "R", Protocol.BTN_RIGHT_SHOULDER, isTrapezoidRight = true)
    )

    private val faceButtons = listOf(
        FaceBtn("TRI", Protocol.BTN_Y, Color.parseColor("#84E600")), // △ Top (Neon Green)
        FaceBtn("CIR", Protocol.BTN_B, Color.parseColor("#F87171")), // ○ Right
        FaceBtn("CRO", Protocol.BTN_A, Color.parseColor("#60A5FA")), // ✕ Bottom
        FaceBtn("SQU", Protocol.BTN_X, Color.parseColor("#E879F9"))  // □ Left
    )

    private val dpadArms = listOf(
        DpadArm("UP", Protocol.BTN_DPAD_UP, 0),
        DpadArm("RIGHT", Protocol.BTN_DPAD_RIGHT, 1),
        DpadArm("DOWN", Protocol.BTN_DPAD_DOWN, 2),
        DpadArm("LEFT", Protocol.BTN_DPAD_LEFT, 3)
    )

    private var dpadCenterX = 0f
    private var dpadCenterY = 0f
    private var dpadHitRadius = 0f
    private var dpadPointerId = MotionEvent.INVALID_POINTER_ID
    private var dpadMask = 0
    private var turboActive = false

    private val pointerMap = HashMap<Int, String>()
    private val pressedIds = HashSet<String>()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val path = Path()
    private val dp: Float get() = resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(w: Float, h: Float) {
        val sc = controlScale.coerceIn(0.75f, 1.22f)
        val unit = min(w * 0.145f, h * 0.255f) * sc
        val padX = w * 0.045f
        val topY = h * 0.055f

        // Top L / R trapezoid bumpers
        val bumpW = w * 0.115f
        val bumpH = h * 0.092f
        topButtons[0].rect.set(padX, topY, padX + bumpW, topY + bumpH) // L
        topButtons[4].rect.set(w - padX - bumpW, topY, w - padX, topY + bumpH) // R

        // Top center row: [▷]  [SELECT]  [START]
        val midH = h * 0.078f
        val midY = topY + (bumpH - midH) * 0.5f
        val turboW = bumpW * 0.62f
        val pillW = bumpW * 0.72f
        val pillGap = w * 0.020f
        val groupGap = w * 0.075f
        val totalCenterW = turboW + groupGap + pillW + pillGap + pillW
        val cxStart = (w - totalCenterW) * 0.5f
        topButtons[1].rect.set(cxStart, midY, cxStart + turboW, midY + midH) // TURBO [▷]
        val selX = cxStart + turboW + groupGap
        topButtons[2].rect.set(selX, midY, selX + pillW, midY + midH) // SELECT
        topButtons[3].rect.set(selX + pillW + pillGap, midY, selX + pillW * 2f + pillGap, midY + midH) // START

        // Left Analog Stick (far left, mid-lower)
        leftStick.cx = padX + unit * 0.78f
        leftStick.cy = h * 0.62f
        leftStick.baseRadius = unit * 0.66f
        leftStick.knobRadius = unit * 0.44f

        // 4-Way Classic Pentagon D-Pad (right of left stick)
        dpadCenterX = padX + unit * 2.55f
        dpadCenterY = h * 0.69f
        val armOffset = unit * 0.50f
        val armLen = unit * 0.52f
        val armW = unit * 0.43f
        dpadHitRadius = armOffset + armLen * 1.15f
        for (arm in dpadArms) {
            arm.length = armLen
            arm.width = armW
            when (arm.dir) {
                0 -> { arm.cx = dpadCenterX; arm.cy = dpadCenterY - armOffset }
                1 -> { arm.cx = dpadCenterX + armOffset; arm.cy = dpadCenterY }
                2 -> { arm.cx = dpadCenterX; arm.cy = dpadCenterY + armOffset }
                3 -> { arm.cx = dpadCenterX - armOffset; arm.cy = dpadCenterY }
            }
        }

        // Right Face Cluster (△ ○ ✕ □ diamond)
        val faceCX = w - padX - unit * 1.25f
        val faceCY = h * 0.55f
        val faceSpread = unit * 0.72f
        val faceR = unit * 0.39f
        faceButtons[0].apply { cx = faceCX; cy = faceCY - faceSpread; radius = faceR } // △
        faceButtons[1].apply { cx = faceCX + faceSpread; cy = faceCY; radius = faceR } // ○
        faceButtons[2].apply { cx = faceCX; cy = faceCY + faceSpread; radius = faceR } // ✕
        faceButtons[3].apply { cx = faceCX - faceSpread; cy = faceCY; radius = faceR } // □

        // Secondary Right Analog Stick (below-left of diamond, exact PPSSPP layout)
        rightStick.cx = faceCX - unit * 1.62f
        rightStick.cy = h * 0.73f
        rightStick.baseRadius = unit * 0.55f
        rightStick.knobRadius = unit * 0.37f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        // Draw top bumpers + turbo + SELECT + START
        for (b in topButtons) {
            val active = if (b.isTurbo) turboActive else b.id in pressedIds
            drawTopButton(canvas, b, active)
        }

        // Draw D-Pad pointed pentagons
        for (arm in dpadArms) {
            val active = (dpadMask and arm.mask) != 0
            drawDpadArm(canvas, arm, active)
        }

        // Draw both stippled analog sticks
        drawStippledStick(canvas, leftStick)
        drawStippledStick(canvas, rightStick)

        // Draw PlayStation △ / ○ / ✕ / □ face buttons
        for (fb in faceButtons) {
            drawFaceButton(canvas, fb, fb.id in pressedIds)
        }
    }

    private fun drawTopButton(canvas: Canvas, b: RectBtn, active: Boolean) {
        val r = b.rect
        val neon = Color.parseColor("#84E600")
        val outline = if (active) neon else Color.argb(175, 226, 232, 240)
        val fillCol = if (active) Color.argb(56, 132, 230, 0) else Color.argb(14, 255, 255, 255)
        val sw = (if (active) 2.2f else 1.45f) * dp

        if (b.isTrapezoidLeft || b.isTrapezoidRight) {
            val slope = r.height() * 0.34f
            path.reset()
            if (b.isTrapezoidLeft) {
                path.moveTo(r.left + slope, r.top)
                path.lineTo(r.right, r.top)
                path.lineTo(r.right, r.bottom)
                path.lineTo(r.left, r.bottom)
            } else {
                path.moveTo(r.left, r.top)
                path.lineTo(r.right - slope, r.top)
                path.lineTo(r.right, r.bottom)
                path.lineTo(r.left, r.bottom)
            }
            path.close()
            fillPaint.color = fillCol
            canvas.drawPath(path, fillPaint)
            strokePaint.strokeWidth = sw
            strokePaint.color = outline
            canvas.drawPath(path, strokePaint)
        } else {
            fillPaint.color = fillCol
            canvas.drawRect(r, fillPaint)
            strokePaint.strokeWidth = sw
            strokePaint.color = outline
            canvas.drawRect(r, strokePaint)
        }

        if (b.isTurbo) {
            val cx = r.centerX()
            val cy = r.centerY()
            val hs = r.height() * 0.28f
            path.reset()
            path.moveTo(cx - hs * 0.6f, cy - hs)
            path.lineTo(cx + hs * 0.85f, cy)
            path.lineTo(cx - hs * 0.6f, cy + hs)
            path.close()
            strokePaint.strokeWidth = (if (active) 2.0f else 1.5f) * dp
            strokePaint.color = outline
            if (active) {
                fillPaint.color = Color.argb(140, 132, 230, 0)
                canvas.drawPath(path, fillPaint)
            }
            canvas.drawPath(path, strokePaint)
        } else {
            textPaint.color = if (active) Color.parseColor("#B8FF1A") else Color.argb(215, 226, 232, 240)
            textPaint.textSize = if (b.label.length == 1) r.height() * 0.44f else r.height() * 0.36f
            val y = r.centerY() - (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.drawText(b.label, r.centerX(), y, textPaint)
        }
    }

    private fun drawDpadArm(canvas: Canvas, arm: DpadArm, active: Boolean) {
        val hw = arm.width * 0.5f
        val hl = arm.length * 0.5f
        val tip = hl * 0.42f
        val neon = Color.parseColor("#84E600")
        val outline = if (active) neon else Color.argb(180, 226, 232, 240)

        canvas.save()
        canvas.translate(arm.cx, arm.cy)
        // Rotate so local "up" (-Y) points to arm's outward direction (Wait: pentagon tip points INWARD like PPSSPP!)
        when (arm.dir) {
            0 -> canvas.rotate(0f)    // UP button: flat top, arrow points UP, tip points DOWN toward center
            1 -> canvas.rotate(90f)
            2 -> canvas.rotate(180f)
            3 -> canvas.rotate(270f)
        }

        path.reset()
        path.moveTo(-hw, -hl)
        path.lineTo(hw, -hl)
        path.lineTo(hw, hl - tip)
        path.lineTo(0f, hl)
        path.lineTo(-hw, hl - tip)
        path.close()

        fillPaint.color = if (active) Color.argb(66, 132, 230, 0) else Color.argb(12, 255, 255, 255)
        canvas.drawPath(path, fillPaint)
        strokePaint.strokeWidth = (if (active) 2.2f else 1.45f) * dp
        strokePaint.color = outline
        canvas.drawPath(path, strokePaint)

        // Small directional triangle chevron pointing outward
        val ts = hw * 0.42f
        val ty = -hl * 0.24f
        path.reset()
        path.moveTo(0f, ty - ts * 0.85f)
        path.lineTo(ts * 0.85f, ty + ts * 0.65f)
        path.lineTo(-ts * 0.85f, ty + ts * 0.65f)
        path.close()
        strokePaint.strokeWidth = 1.45f * dp
        strokePaint.color = if (active) Color.parseColor("#B8FF1A") else outline
        canvas.drawPath(path, strokePaint)
        canvas.restore()
    }

    private fun drawStippledStick(canvas: Canvas, s: StickZone) {
        val active = s.activePointerId != MotionEvent.INVALID_POINTER_ID
        val neon = Color.parseColor("#84E600")
        val ringCol = if (active) neon else Color.argb(165, 226, 232, 240)

        // Outer base ring
        fillPaint.color = Color.argb(14, 255, 255, 255)
        canvas.drawCircle(s.cx, s.cy, s.baseRadius, fillPaint)
        strokePaint.strokeWidth = (if (active) 2.1f else 1.45f) * dp
        strokePaint.color = ringCol
        canvas.drawCircle(s.cx, s.cy, s.baseRadius, strokePaint)

        // Subtle inner guide ring
        strokePaint.strokeWidth = 1.0f * dp
        strokePaint.color = Color.argb(if (active) 95 else 52, 226, 232, 240)
        canvas.drawCircle(s.cx, s.cy, s.baseRadius * 0.82f, strokePaint)

        // Movable knob cap with stippled PPSSPP dot texture
        val maxTravel = s.baseRadius * 0.50f
        val kx = s.cx + s.dx * maxTravel
        val ky = s.cy + s.dy * maxTravel
        val kr = s.knobRadius

        fillPaint.color = if (active) Color.argb(46, 132, 230, 0) else Color.argb(24, 18, 22, 28)
        canvas.drawCircle(kx, ky, kr, fillPaint)

        // Stippled concentric dot rings (faithful to the reference image!)
        fillPaint.color = if (active) Color.argb(225, 184, 255, 26) else Color.argb(175, 226, 232, 240)
        val dotR = maxOf(0.85f * dp, kr * 0.032f)
        canvas.drawCircle(kx, ky, dotR, fillPaint)
        val rings = 5
        for (ri in 1..rings) {
            val rr = (kr * 0.84f) * (ri.toFloat() / rings)
            val count = ri * 7
            val angleOff = if (ri % 2 == 0) Math.PI / count else 0.0
            for (j in 0 until count) {
                val a = (2.0 * Math.PI * j) / count + angleOff
                canvas.drawCircle(kx + (cos(a) * rr).toFloat(), ky + (sin(a) * rr).toFloat(), dotR, fillPaint)
            }
        }

        // Crisp knob perimeter ring
        strokePaint.strokeWidth = (if (active) 2.2f else 1.55f) * dp
        strokePaint.color = ringCol
        canvas.drawCircle(kx, ky, kr, strokePaint)
    }

    private fun drawFaceButton(canvas: Canvas, fb: FaceBtn, active: Boolean) {
        val outline = if (active) fb.accent else Color.argb(185, 226, 232, 240)
        if (active) {
            strokePaint.strokeWidth = 7f * dp
            strokePaint.color = Color.argb(72, Color.red(fb.accent), Color.green(fb.accent), Color.blue(fb.accent))
            canvas.drawCircle(fb.cx, fb.cy, fb.radius, strokePaint)
        }
        fillPaint.color = if (active) {
            Color.argb(66, Color.red(fb.accent), Color.green(fb.accent), Color.blue(fb.accent))
        } else {
            Color.argb(14, 255, 255, 255)
        }
        canvas.drawCircle(fb.cx, fb.cy, fb.radius, fillPaint)
        strokePaint.strokeWidth = (if (active) 2.3f else 1.5f) * dp
        strokePaint.color = outline
        canvas.drawCircle(fb.cx, fb.cy, fb.radius, strokePaint)

        // Crisp geometric PlayStation symbols (△ ○ ✕ □)
        val s = fb.radius * 0.50f * iconScale.coerceIn(0.75f, 1.25f)
        strokePaint.strokeWidth = (if (active) 2.4f else 1.85f) * dp
        strokePaint.color = if (active) Color.WHITE else outline
        when (fb.id) {
            "TRI" -> {
                path.reset()
                path.moveTo(fb.cx, fb.cy - s * 1.05f)
                path.lineTo(fb.cx + s * 1.02f, fb.cy + s * 0.78f)
                path.lineTo(fb.cx - s * 1.02f, fb.cy + s * 0.78f)
                path.close()
                canvas.drawPath(path, strokePaint)
            }
            "CIR" -> {
                canvas.drawCircle(fb.cx, fb.cy, s * 0.90f, strokePaint)
            }
            "CRO" -> {
                val c = s * 0.78f
                canvas.drawLine(fb.cx - c, fb.cy - c, fb.cx + c, fb.cy + c, strokePaint)
                canvas.drawLine(fb.cx + c, fb.cy - c, fb.cx - c, fb.cy + c, strokePaint)
            }
            "SQU" -> {
                val q = s * 0.78f
                canvas.drawRect(fb.cx - q, fb.cy - q, fb.cx + q, fb.cy + q, strokePaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(idx)
                val y = event.getY(idx)
                handleDown(pid, x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    handleMove(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                handleUp(pid)
            }
            MotionEvent.ACTION_CANCEL -> {
                resetAllTouches()
                return true
            }
        }
        pushState()
        invalidate()
        return true
    }

    private fun handleDown(pid: Int, x: Float, y: Float) {
        // 1. Top bumpers / turbo / SELECT / START
        for (b in topButtons) {
            val pad = 8f * dp
            if (x >= b.rect.left - pad && x <= b.rect.right + pad && y >= b.rect.top - pad && y <= b.rect.bottom + pad) {
                if (b.isTurbo) {
                    turboActive = !turboActive
                    onKeyEvent?.invoke("Tab", turboActive)
                    Haptics.heavy(context, hapticsEnabled)
                    pointerMap[pid] = "TURBO"
                } else {
                    pointerMap[pid] = "TOP:${b.id}"
                    pressedIds.add(b.id)
                    Haptics.heavy(context, hapticsEnabled)
                }
                return
            }
        }

        // 2. Face cluster (△ ○ ✕ □)
        hitFaceButton(x, y)?.let { fb ->
            pointerMap[pid] = "FACE:${fb.id}"
            pressedIds.add(fb.id)
            Haptics.click(context, hapticsEnabled)
            return
        }

        // 3. Left & Right Analog Sticks
        if (leftStick.activePointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - leftStick.cx, y - leftStick.cy) <= leftStick.baseRadius * 1.40f
        ) {
            leftStick.activePointerId = pid
            updateStick(leftStick, x, y)
            Haptics.click(context, hapticsEnabled)
            return
        }
        if (rightStick.activePointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - rightStick.cx, y - rightStick.cy) <= rightStick.baseRadius * 1.40f
        ) {
            rightStick.activePointerId = pid
            updateStick(rightStick, x, y)
            Haptics.click(context, hapticsEnabled)
            return
        }

        // 4. D-Pad (with diagonals)
        if (dpadPointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - dpadCenterX, y - dpadCenterY) <= dpadHitRadius * 1.25f
        ) {
            dpadPointerId = pid
            updateDpad(x, y)
            return
        }
    }

    private fun handleMove(pid: Int, x: Float, y: Float) {
        if (pid == leftStick.activePointerId) {
            updateStick(leftStick, x, y)
            return
        }
        if (pid == rightStick.activePointerId) {
            updateStick(rightStick, x, y)
            return
        }
        if (pid == dpadPointerId) {
            updateDpad(x, y)
            return
        }
        val tag = pointerMap[pid] ?: return
        if (tag.startsWith("FACE:")) {
            val prevId = tag.removePrefix("FACE:")
            val next = hitFaceButton(x, y)
            if (next != null && next.id != prevId) {
                pressedIds.remove(prevId)
                pressedIds.add(next.id)
                pointerMap[pid] = "FACE:${next.id}"
                Haptics.click(context, hapticsEnabled)
            }
        }
    }

    private fun handleUp(pid: Int) {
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
        val tag = pointerMap.remove(pid) ?: return
        if (tag.startsWith("TOP:")) pressedIds.remove(tag.removePrefix("TOP:"))
        if (tag.startsWith("FACE:")) pressedIds.remove(tag.removePrefix("FACE:"))
    }

    private fun hitFaceButton(x: Float, y: Float): FaceBtn? {
        var best: FaceBtn? = null
        var bestDist = Float.MAX_VALUE
        for (fb in faceButtons) {
            val d = hypot(x - fb.cx, y - fb.cy)
            if (d <= fb.radius * 1.28f && d < bestDist) {
                best = fb
                bestDist = d
            }
        }
        return best
    }

    private fun updateStick(s: StickZone, x: Float, y: Float) {
        val maxDist = s.baseRadius * 0.72f
        val rawX = (x - s.cx) / maxDist
        val rawY = (y - s.cy) / maxDist
        val mag = hypot(rawX, rawY)
        val clampedX = if (mag > 1f) rawX / mag else rawX
        val clampedY = if (mag > 1f) rawY / mag else rawY
        val cmag = hypot(clampedX, clampedY)
        if (cmag < stickDeadzone) {
            s.dx = 0f
            s.dy = 0f
        } else {
            val scaled = ((cmag - stickDeadzone) / (1f - stickDeadzone)).coerceIn(0f, 1f)
            val gain = if (s.isRight) rightStickSensitivity.coerceIn(0.20f, 1.50f) else 1f
            val finalMag = (scaled * gain).coerceIn(0f, 1f)
            s.dx = (clampedX / cmag) * finalMag
            s.dy = (clampedY / cmag) * finalMag
        }
    }

    private fun updateDpad(x: Float, y: Float) {
        val dx = x - dpadCenterX
        val dy = y - dpadCenterY
        val dist = hypot(dx, dy)
        val next = if (dist < dpadHitRadius * 0.14f) {
            0
        } else {
            val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
            when {
                deg >= -22.5 && deg < 22.5 -> Protocol.BTN_DPAD_RIGHT
                deg >= 22.5 && deg < 67.5 -> Protocol.BTN_DPAD_RIGHT or Protocol.BTN_DPAD_DOWN
                deg >= 67.5 && deg < 112.5 -> Protocol.BTN_DPAD_DOWN
                deg >= 112.5 && deg < 157.5 -> Protocol.BTN_DPAD_DOWN or Protocol.BTN_DPAD_LEFT
                deg >= -67.5 && deg < -22.5 -> Protocol.BTN_DPAD_RIGHT or Protocol.BTN_DPAD_UP
                deg >= -112.5 && deg < -67.5 -> Protocol.BTN_DPAD_UP
                deg >= -157.5 && deg < -112.5 -> Protocol.BTN_DPAD_UP or Protocol.BTN_DPAD_LEFT
                else -> Protocol.BTN_DPAD_LEFT
            }
        }
        if (next != dpadMask) {
            dpadMask = next
            if (next != 0) Haptics.click(context, hapticsEnabled)
        }
    }

    private fun pushState() {
        var mask = dpadMask
        for (b in topButtons) if (!b.isTurbo && b.id in pressedIds) mask = mask or b.mask
        for (fb in faceButtons) if (fb.id in pressedIds) mask = mask or fb.mask
        state.btns = mask
        state.lx = leftStick.dx
        state.ly = -leftStick.dy
        state.rx = rightStick.dx
        state.ry = -rightStick.dy
        state.lt = 0f
        state.rt = 0f
        onStateChanged?.invoke(state.copy())
    }

    fun resetAllTouches() {
        if (turboActive) {
            turboActive = false
            onKeyEvent?.invoke("Tab", false)
        }
        pointerMap.clear()
        pressedIds.clear()
        dpadPointerId = MotionEvent.INVALID_POINTER_ID
        dpadMask = 0
        leftStick.activePointerId = MotionEvent.INVALID_POINTER_ID
        leftStick.dx = 0f
        leftStick.dy = 0f
        rightStick.activePointerId = MotionEvent.INVALID_POINTER_ID
        rightStick.dx = 0f
        rightStick.dy = 0f
        state.btns = 0
        state.lx = 0f; state.ly = 0f
        state.rx = 0f; state.ry = 0f
        state.lt = 0f; state.rt = 0f
        onStateChanged?.invoke(state.copy())
        invalidate()
    }
}
