package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
 * Tekken / Arcade Fighting Game 3D OLED Black Controller.
 *
 * Left: Oversized 8-way Arcade D-Pad with instant diagonal sensitivity (EWGF / QCF / KBD).
 * Right: Ergonomic angled 2x2 Tekken Limb Layout (1=LP/X, 2=RP/Y, 3=LK/A, 4=RK/B) with 3D dome buttons
 *        and punch/kick icons, plus one-tap multi-button combo keys: 1+2, 3+4, 1+3, 2+4, HEAT, RAGE.
 */
class FighterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onStateChanged: ((Protocol.GamepadState) -> Unit)? = null
    var onKeyEvent: ((String, Boolean) -> Unit)? = null
    var hapticsEnabled: Boolean = true
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f
    var keyboardTekkenMode: Boolean = true // Default ON: sends WASD + UIJK directly (bypasses Slot-0 issues!)

    private val activeKbKeys = HashSet<String>()
    private val modeToggleRect = RectF()

    fun refreshLayout() {
        if (width > 0 && height > 0) {
            layoutControls(width.toFloat(), height.toFloat())
            invalidate()
        }
    }

    private val state = Protocol.GamepadState()

    private data class FightButton(
        val id: String,
        val title: String,
        val sub: String,
        val icon: String,
        val mask: Int,
        val rtValue: Float = 0f,
        val ltValue: Float = 0f,
        val accent: Int,
        val isDome: Boolean = true,
        val rect: RectF = RectF(),
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    )

    // Tekken standard notations: 1=X/U, 2=Y/I, 3=A/J, 4=B/K
    private val limbButtons = listOf(
        FightButton("1", "1", "LP • U/X", "punch", Protocol.BTN_X, accent = Color.parseColor("#60A5FA")),
        FightButton("2", "2", "RP • I/Y", "punch", Protocol.BTN_Y, accent = Color.parseColor("#FACC15")),
        FightButton("3", "3", "LK • J/A", "kick", Protocol.BTN_A, accent = Color.parseColor("#4ADE80")),
        FightButton("4", "4", "RK • K/B", "kick", Protocol.BTN_B, accent = Color.parseColor("#F87171"))
    )

    private val macroButtons = listOf(
        // Top mini system strip
        FightButton("LB", "LB", "ASSIST", "", Protocol.BTN_LEFT_SHOULDER, accent = Color.WHITE, isDome = false),
        FightButton("BACK", "RESET", "", "reset", Protocol.BTN_BACK, accent = Color.WHITE, isDome = false),
        FightButton("START", "PAUSE", "", "pause", Protocol.BTN_START, accent = Color.WHITE, isDome = false),
        // Combo macros (simultaneous button presses)
        FightButton("12", "1+2", "THROW", "grab", Protocol.BTN_X or Protocol.BTN_Y, accent = Color.parseColor("#C084FC"), isDome = false),
        FightButton("34", "3+4", "STANCE", "kick", Protocol.BTN_A or Protocol.BTN_B, accent = Color.parseColor("#38BDF8"), isDome = false),
        FightButton("13", "1+3", "L-GRAB", "grab", Protocol.BTN_X or Protocol.BTN_A, accent = Color.parseColor("#E5E5E5"), isDome = false),
        FightButton("24", "2+4", "R-GRAB", "grab", Protocol.BTN_Y or Protocol.BTN_B, accent = Color.parseColor("#E5E5E5"), isDome = false),
        // Tekken 8 Heat Burst (R2/RT) & Rage Art (R1/RB)
        FightButton("HEAT", "HEAT", "R2", "flame", 0, rtValue = 1f, accent = Color.parseColor("#FB923C"), isDome = false),
        FightButton("RAGE", "RAGE", "R1", "bolt", Protocol.BTN_RIGHT_SHOULDER, accent = Color.parseColor("#F43F5E"), isDome = false)
    )

    private val dpadRect = RectF()
    private var dpadPointerId = MotionEvent.INVALID_POINTER_ID
    private var dpadMask = 0
    private var dpadVisualX = 0f
    private var dpadVisualY = 0f

    // pointerId -> buttonId (supports sliding thumbs across 1,2,3,4)
    private val pointerAssignments = HashMap<Int, String>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subPaint = Ui3D.makeSubTextPaint()
    private val chevPath = Path()
    private val crossPath = Path()

    private val dp: Float get() = resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(w: Float, h: Float) {
        val padX = w * 0.036f
        val topY = h * 0.045f

        // Top mini strip (LB • RESET • PAUSE)
        val sysW = w * 0.095f
        val sysH = h * 0.095f
        val sysGap = w * 0.012f
        findMacro("LB").rect.set(padX, topY, padX + sysW, topY + sysH)
        modeToggleRect.set(padX + sysW + sysGap, topY, padX + sysW * 2.25f + sysGap, topY + sysH)
        findMacro("BACK").rect.set(w * 0.5f - sysW - sysGap * 0.5f, topY, w * 0.5f - sysGap * 0.5f, topY + sysH)
        findMacro("START").rect.set(w * 0.5f + sysGap * 0.5f, topY, w * 0.5f + sysW + sysGap * 0.5f, topY + sysH)

        val sc = controlScale.coerceIn(0.75f, 1.22f)
        // Left: Oversized Precision 8-Way Arcade D-Pad
        val dpadSize = (min(w * 0.30f, h * 0.62f) * sc).coerceAtMost(min(w * 0.33f, h * 0.67f))
        val dpadCx = padX + dpadSize * 0.56f
        val dpadCy = h * 0.57f
        dpadRect.set(
            dpadCx - dpadSize * 0.5f,
            dpadCy - dpadSize * 0.5f,
            dpadCx + dpadSize * 0.5f,
            dpadCy + dpadSize * 0.5f
        )

        // Center-Right Combo Column: 1+2, 3+4, 1+3, 2+4
        val macroW = w * 0.125f
        val macroH = h * 0.155f
        val macroGap = h * 0.028f
        val colLeft = w * 0.43f
        val colStartY = h * 0.21f
        val row1Y = colStartY
        val row2Y = colStartY + macroH + macroGap
        val row3Y = row2Y + macroH + macroGap
        val row4Y = row3Y + macroH + macroGap

        findMacro("12").rect.set(colLeft, row1Y, colLeft + macroW, row1Y + macroH)
        findMacro("34").rect.set(colLeft, row2Y, colLeft + macroW, row2Y + macroH)
        findMacro("13").rect.set(colLeft, row3Y, colLeft + macroW, row3Y + macroH)
        findMacro("24").rect.set(colLeft, row4Y, colLeft + macroW, row4Y + macroH)

        // Top-right Tekken 8 HEAT (RT) & RAGE (RB)
        val hrW = w * 0.145f
        val hrH = h * 0.125f
        val hrGap = w * 0.014f
        val rightEdge = w - padX
        findMacro("RAGE").rect.set(rightEdge - hrW, topY, rightEdge, topY + hrH)
        findMacro("HEAT").rect.set(rightEdge - hrW * 2f - hrGap, topY, rightEdge - hrW - hrGap, topY + hrH)

        // Right: Classic Angled Tekken 2×2 Arcade Limb Layout (1, 2 top; 3, 4 bottom)
        val btnR = (min(w * 0.069f, h * 0.138f) * sc).coerceAtMost(min(w * 0.078f, h * 0.155f))
        val spaceX = btnR * 2.40f
        val spaceY = btnR * 2.22f
        val tilt = btnR * 0.36f // Authentic arcade wrist angle
        val gridCx = w * 0.785f
        val gridCy = h * 0.59f

        findLimb("1").apply { cx = gridCx - spaceX * 0.5f; cy = gridCy - spaceY * 0.5f + tilt; radius = btnR }
        findLimb("2").apply { cx = gridCx + spaceX * 0.5f; cy = gridCy - spaceY * 0.5f - tilt; radius = btnR }
        findLimb("3").apply { cx = gridCx - spaceX * 0.5f; cy = gridCy + spaceY * 0.5f + tilt; radius = btnR }
        findLimb("4").apply { cx = gridCx + spaceX * 0.5f; cy = gridCy + spaceY * 0.5f - tilt; radius = btnR }
    }

    private fun findLimb(id: String): FightButton = limbButtons.first { it.id == id }
    private fun findMacro(id: String): FightButton = macroButtons.first { it.id == id }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        // Left oversized 3D octagonal arcade D-Pad
        drawArcadeDpad(canvas)

        // KB • TK / XBOX mode switch rounded-square 3D button
        Ui3D.drawXboxSquare3D(
            canvas, modeToggleRect, modeToggleRect.height() * 0.28f,
            Color.parseColor("#4ADE80"), keyboardTekkenMode, dp,
            fillPaint, strokePaint
        )
        textPaint.textSize = min(modeToggleRect.height() * 0.27f, 12.5f * dp)
        textPaint.color = if (keyboardTekkenMode) Color.BLACK else Color.parseColor("#E4E4E7")
        canvas.drawText(
            if (keyboardTekkenMode) "KB • TK" else "XBOX",
            modeToggleRect.centerX(),
            modeToggleRect.centerY() + textPaint.textSize * 0.34f,
            textPaint
        )

        // Right angled limb backing plate
        val b1 = findLimb("1")
        val b4 = findLimb("4")
        val plateCx = (b1.cx + b4.cx) * 0.5f
        val plateCy = (b1.cy + b4.cy) * 0.5f
        val plateR = hypot(b4.cx - plateCx, b4.cy - plateCy) + b1.radius * 1.24f
        fillPaint.color = Color.parseColor("#08080A")
        canvas.drawCircle(plateCx, plateCy, plateR, fillPaint)
        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = Color.parseColor("#1B1B1F")
        canvas.drawCircle(plateCx, plateCy, plateR, strokePaint)

        // Subtle connecting brackets showing 1+2 and 3+4 pairs
        val b2 = findLimb("2")
        val b3 = findLimb("3")
        strokePaint.strokeWidth = 3f * dp
        strokePaint.color = Color.parseColor("#1E1E24")
        canvas.drawLine(b1.cx, b1.cy, b2.cx, b2.cy, strokePaint)
        canvas.drawLine(b3.cx, b3.cy, b4.cx, b4.cy, strokePaint)

        val activeIds = pointerAssignments.values.toHashSet()

        // Draw Rounded-Square 3D Tekken Limb Buttons (1, 2, 3, 4)
        for (b in limbButtons) {
            val pressed = b.id in activeIds
            val h = b.radius * 0.94f
            val r = RectF(b.cx - h, b.cy - h, b.cx + h, b.cy + h)
            Ui3D.drawXboxSquare3D(canvas, r, h * 0.46f, b.accent, pressed, dp, fillPaint, strokePaint)

            // 3D Punch / Kick icon at upper portion (safely clamped inside dome)
            val iconTint = if (pressed) Color.BLACK else b.accent
            val limbIconSize = (b.radius * 0.50f * iconScale).coerceIn(b.radius * 0.32f, b.radius * 0.62f)
            Ui3D.drawIcon(canvas, b.icon, b.cx, b.cy - b.radius * 0.34f, limbIconSize, iconTint, iconPaint)

            // Big Tekken notation numeral (1, 2, 3, 4)
            textPaint.textSize = b.radius * 0.62f
            textPaint.color = if (pressed) Color.BLACK else Color.WHITE
            canvas.drawText(b.title, b.cx, b.cy + b.radius * 0.36f, textPaint)

            // Tiny sub label (LP • X)
            subPaint.textSize = b.radius * 0.21f
            subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#8A8A93")
            canvas.drawText(b.sub, b.cx, b.cy + b.radius * 0.68f, subPaint)
        }

        // Draw Rounded-Square 3D Macro & System Buttons
        for (b in macroButtons) {
            val pressed = b.id in activeIds
            val isSpecial = b.id == "HEAT" || b.id == "RAGE" || b.id == "12" || b.id == "34"
            Ui3D.drawXboxSquare3D(
                canvas, b.rect, min(b.rect.width(), b.rect.height()) * 0.26f, b.accent, pressed, dp,
                fillPaint, strokePaint
            )

            val tint = when {
                pressed -> Color.BLACK
                isSpecial -> b.accent
                else -> Color.parseColor("#D4D4D8")
            }

            if (b.icon.isNotEmpty()) {
                val maxIcon = min(b.rect.height() * 0.50f, b.rect.width() * 0.22f)
                val iconSize = (min(b.rect.height() * 0.42f, 17f * dp) * iconScale).coerceAtMost(maxIcon)
                val iconX = b.rect.left + iconSize * 0.92f
                Ui3D.drawIcon(canvas, b.icon, iconX, b.rect.centerY(), iconSize, tint, iconPaint)

                val textCx = b.rect.centerX() + iconSize * 0.45f
                if (b.sub.isNotEmpty()) {
                    textPaint.textSize = min(b.rect.height() * 0.29f, 14f * dp)
                    textPaint.color = tint
                    canvas.drawText(b.title, textCx, b.rect.centerY() - 1f * dp, textPaint)
                    subPaint.textSize = min(b.rect.height() * 0.19f, 9.5f * dp)
                    subPaint.color = if (pressed) Color.parseColor("#171717") else Color.parseColor("#737373")
                    canvas.drawText(b.sub, textCx, b.rect.centerY() + subPaint.textSize * 1.25f, subPaint)
                } else {
                    textPaint.textSize = min(b.rect.height() * 0.28f, 12.5f * dp)
                    textPaint.color = tint
                    canvas.drawText(b.title, textCx, b.rect.centerY() + textPaint.textSize * 0.35f, textPaint)
                }
            } else {
                textPaint.textSize = min(b.rect.height() * 0.30f, 13f * dp)
                textPaint.color = tint
                canvas.drawText(b.title, b.rect.centerX(), b.rect.centerY() + textPaint.textSize * 0.34f, textPaint)
            }
        }
    }

    private fun drawArcadeDpad(canvas: Canvas) {
        val cx = dpadRect.centerX()
        val cy = dpadRect.centerY()
        val r = dpadRect.width() * 0.5f

        // Recessed 3D octagonal/circular gate well
        fillPaint.shader = RadialGradient(
            cx, cy, r * 1.12f,
            Color.parseColor("#08080A"), Color.parseColor("#17171B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 1.08f, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 1.4f * dp
        strokePaint.color = if (dpadMask != 0) Color.parseColor("#52525B") else Color.parseColor("#26262C")
        canvas.drawCircle(cx, cy, r * 1.08f, strokePaint)

        // Subtle 8-way diagonal indicator dots on the outer gate
        for (i in 0 until 8) {
            val ang = Math.toRadians(i * 45.0)
            val tx = cx + (Math.cos(ang) * r * 0.94f).toFloat()
            val ty = cy + (Math.sin(ang) * r * 0.94f).toFloat()
            val isActive = isGateDotActive(i)
            fillPaint.color = if (isActive) Color.WHITE else Color.parseColor("#2B2B31")
            canvas.drawCircle(tx, ty, (if (isActive) 3.4f else 2f) * dp, fillPaint)
        }

        // Raised 3D D-Pad cross plate (tilts visually toward pressed direction!)
        val tiltX = dpadVisualX * 4f * dp
        val tiltY = dpadVisualY * 4f * dp
        val arm = r * 0.34f
        val span = r * 0.80f
        val cr = 12f * dp

        // Drop shadow underneath cross
        crossPath.reset()
        crossPath.addRoundRect(cx - arm, cy - span + 5f * dp, cx + arm, cy + span + 5f * dp, cr, cr, Path.Direction.CW)
        crossPath.addRoundRect(cx - span, cy - arm + 5f * dp, cx + span, cy + arm + 5f * dp, cr, cr, Path.Direction.CW)
        fillPaint.color = Color.parseColor("#040405")
        canvas.drawPath(crossPath, fillPaint)

        // Sculpted cross surface
        val ccx = cx + tiltX
        val ccy = cy + tiltY
        crossPath.reset()
        crossPath.addRoundRect(ccx - arm, ccy - span, ccx + arm, ccy + span, cr, cr, Path.Direction.CW)
        crossPath.addRoundRect(ccx - span, ccy - arm, ccx + span, ccy + arm, cr, cr, Path.Direction.CW)
        fillPaint.shader = RadialGradient(
            ccx - r * 0.18f, ccy - r * 0.22f, r * 1.15f,
            Color.parseColor("#2B2B30"), Color.parseColor("#111114"),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(crossPath, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 1.2f * dp
        strokePaint.color = Color.parseColor("#3B3B42")
        canvas.drawRoundRect(ccx - arm, ccy - span, ccx + arm, ccy + span, cr, cr, strokePaint)
        canvas.drawRoundRect(ccx - span, ccy - arm, ccx + span, ccy + arm, cr, cr, strokePaint)
        fillPaint.color = Color.parseColor("#1C1C20")
        canvas.drawRect(ccx - arm + 1.5f * dp, ccy - arm + 1.5f * dp, ccx + arm - 1.5f * dp, ccy + arm - 1.5f * dp, fillPaint)

        // Center concave thumb pivot
        Ui3D.drawDomeCircle(canvas, ccx, ccy, arm * 0.44f, Color.WHITE, false, dp, fillPaint, strokePaint, coloredIdleRim = false)

        // Glowing directional chevrons
        val dist = span * 0.67f
        val chev = arm * 0.34f
        drawChevron(canvas, ccx, ccy - dist, chev, 0f, (dpadMask and Protocol.BTN_DPAD_UP) != 0)
        drawChevron(canvas, ccx, ccy + dist, chev, 180f, (dpadMask and Protocol.BTN_DPAD_DOWN) != 0)
        drawChevron(canvas, ccx - dist, ccy, chev, -90f, (dpadMask and Protocol.BTN_DPAD_LEFT) != 0)
        drawChevron(canvas, ccx + dist, ccy, chev, 90f, (dpadMask and Protocol.BTN_DPAD_RIGHT) != 0)
    }

    private fun isGateDotActive(idx: Int): Boolean {
        val up = (dpadMask and Protocol.BTN_DPAD_UP) != 0
        val down = (dpadMask and Protocol.BTN_DPAD_DOWN) != 0
        val left = (dpadMask and Protocol.BTN_DPAD_LEFT) != 0
        val right = (dpadMask and Protocol.BTN_DPAD_RIGHT) != 0
        return when (idx) {
            0 -> right && !up && !down
            1 -> right && down
            2 -> down && !left && !right
            3 -> left && down
            4 -> left && !up && !down
            5 -> left && up
            6 -> up && !left && !right
            7 -> right && up
            else -> false
        }
    }

    private fun drawChevron(canvas: Canvas, x: Float, y: Float, size: Float, rotDeg: Float, active: Boolean) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotDeg)
        chevPath.reset()
        chevPath.moveTo(-size, size * 0.45f)
        chevPath.lineTo(0f, -size * 0.55f)
        chevPath.lineTo(size, size * 0.45f)
        strokePaint.strokeWidth = (if (active) 2.8f else 2f) * dp
        strokePaint.color = if (active) Color.WHITE else Color.parseColor("#63636B")
        canvas.drawPath(chevPath, strokePaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                assignPointer(event.getPointerId(idx), event.getX(idx), event.getY(idx))
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pid == dpadPointerId) {
                        updateDpad(x, y)
                    } else if (pointerAssignments.containsKey(pid)) {
                        // Allow smooth sliding between 1/2/3/4 limb domes
                        val currentId = pointerAssignments[pid]!!
                        if (currentId in listOf("1", "2", "3", "4")) {
                            findLimbHit(x, y)?.let { hit ->
                                if (hit.id != currentId) {
                                    pointerAssignments[pid] = hit.id
                                    tickHaptic()
                                }
                            }
                        }
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(idx)
                if (pid == dpadPointerId) {
                    dpadPointerId = MotionEvent.INVALID_POINTER_ID
                    dpadMask = 0
                    dpadVisualX = 0f
                    dpadVisualY = 0f
                } else {
                    pointerAssignments.remove(pid)
                }
            }

            MotionEvent.ACTION_CANCEL -> resetAllTouches()
        }

        emitState()
        invalidate()
        return true
    }

    private fun assignPointer(pid: Int, x: Float, y: Float) {
        if (modeToggleRect.contains(x, y)) {
            releaseAllKbKeys()
            keyboardTekkenMode = !keyboardTekkenMode
            Haptics.doublePulse(context, hapticsEnabled)
            emitState()
            invalidate()
            return
        }
        val dpadR = dpadRect.width() * 0.58f
        if (dpadPointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot(x - dpadRect.centerX(), y - dpadRect.centerY()) <= dpadR
        ) {
            dpadPointerId = pid
            updateDpad(x, y)
            tickHaptic()
            return
        }
        findLimbHit(x, y)?.let { hit ->
            pointerAssignments[pid] = hit.id
            tickHaptic()
            return
        }
        macroButtons.firstOrNull {
            x >= it.rect.left - 8f && x <= it.rect.right + 8f &&
                y >= it.rect.top - 8f && y <= it.rect.bottom + 8f
        }?.let { hit ->
            pointerAssignments[pid] = hit.id
            tickHaptic()
        }
    }

    private fun findLimbHit(x: Float, y: Float): FightButton? {
        return limbButtons.firstOrNull { hypot(x - it.cx, y - it.cy) <= it.radius * 1.18f }
    }

    private fun updateDpad(x: Float, y: Float) {
        val dx = x - dpadRect.centerX()
        val dy = y - dpadRect.centerY()
        val dist = hypot(dx, dy)
        val dead = dpadRect.width() * 0.08f
        if (dist < dead) {
            dpadMask = 0
            dpadVisualX = 0f
            dpadVisualY = 0f
            return
        }
        val norm = min(1f, dist / (dpadRect.width() * 0.35f))
        dpadVisualX = (dx / dist) * norm
        dpadVisualY = (dy / dist) * norm

        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        var mask = 0
        // Generous diagonal zones (50° each diagonal) for effortless EWGF / QCF / Backdash
        if (angle in -65.0..65.0) mask = mask or Protocol.BTN_DPAD_RIGHT
        if (angle >= 115.0 || angle <= -115.0) mask = mask or Protocol.BTN_DPAD_LEFT
        if (angle in 25.0..155.0) mask = mask or Protocol.BTN_DPAD_UP
        if (angle in -155.0..-25.0) mask = mask or Protocol.BTN_DPAD_DOWN
        dpadMask = mask
    }

    fun resetAllTouches() {
        dpadPointerId = MotionEvent.INVALID_POINTER_ID
        dpadMask = 0
        dpadVisualX = 0f
        dpadVisualY = 0f
        pointerAssignments.clear()
        releaseAllKbKeys()
        emitState()
        invalidate()
    }

    private fun releaseAllKbKeys() {
        if (activeKbKeys.isEmpty()) return
        for (k in activeKbKeys.toList()) {
            onKeyEvent?.invoke(k, false)
        }
        activeKbKeys.clear()
    }

    private fun emitState() {
        var mask = dpadMask
        var lt = 0f
        var rt = 0f
        for (id in pointerAssignments.values) {
            val btn = limbButtons.firstOrNull { it.id == id } ?: macroButtons.firstOrNull { it.id == id }
            if (btn != null) {
                mask = mask or btn.mask
                if (btn.ltValue > lt) lt = btn.ltValue
                if (btn.rtValue > rt) rt = btn.rtValue
            }
        }
        state.lx = 0f
        state.ly = 0f
        state.rx = 0f
        state.ry = 0f
        state.lt = lt
        state.rt = rt
        state.btns = mask
        onStateChanged?.invoke(state.copy())

        if (keyboardTekkenMode) {
            val desired = HashSet<String>()
            // Tekken PC standard WASD + UIJK layout
            if ((dpadMask and Protocol.BTN_DPAD_UP) != 0) desired.add("w")
            if ((dpadMask and Protocol.BTN_DPAD_DOWN) != 0) desired.add("s")
            if ((dpadMask and Protocol.BTN_DPAD_LEFT) != 0) desired.add("a")
            if ((dpadMask and Protocol.BTN_DPAD_RIGHT) != 0) desired.add("d")

            for (id in pointerAssignments.values) {
                when (id) {
                    "1" -> desired.add("u")
                    "2" -> desired.add("i")
                    "3" -> desired.add("j")
                    "4" -> desired.add("k")
                    "12" -> { desired.add("u"); desired.add("i") }
                    "34" -> { desired.add("j"); desired.add("k") }
                    "13" -> { desired.add("u"); desired.add("j") }
                    "24" -> { desired.add("i"); desired.add("k") }
                    "HEAT" -> desired.add("o")
                    "RAGE" -> desired.add("p")
                    "LB" -> desired.add("space")
                    "BACK" -> desired.add("r")
                    "START" -> desired.add("esc")
                }
            }
            for (k in desired - activeKbKeys) onKeyEvent?.invoke(k, true)
            for (k in activeKbKeys - desired) onKeyEvent?.invoke(k, false)
            activeKbKeys.clear()
            activeKbKeys.addAll(desired)
        } else {
            releaseAllKbKeys()
        }
    }

    private fun tickHaptic() {
        Haptics.heavy(context, hapticsEnabled)
    }
}
