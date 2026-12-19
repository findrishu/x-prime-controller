package com.pocketpad.controller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Dedicated ACTION / SHOOTER / OPEN-WORLD mode (GTA V, RDR2, Call of Duty, TPS/FPS).
 * Pure-black OLED rounded-square 3D Xbox style with direct Keyboard + Mouse scan codes:
 * - Left: Smooth WASD movement joystick (+ SPRINT lock pill), COVER (Q), CTRL, CROUCH (C)
 * - Center: Huge multi-touch AIM / LOOK glass trackpad (2-finger scroll = weapon switch, 2-finger tap = right click)
 * - Right: Giant FIRE (Mouse Left, hold-and-drag aim + continuous live recoil haptics),
 *          ADS / AIM (Mouse Right, hold-and-drag fine aim + ADS lock), RELOAD (R),
 *          CAR/USE (F), INTERACT (E), JUMP (Space), NADE (G), MELEE (V)
 * - Top bar: PAUSE (ESC), MAP (M), WHEEL (TAB), 1/2/3/4 weapon slots, TYPE
 */
class ActionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface ActionListener {
        fun onMouseMove(dx: Float, dy: Float)
        fun onMouseButton(btn: String, down: Boolean)
        fun onMouseScroll(dy: Float)
        fun onKey(key: String, down: Boolean)
        fun onRequestTypeText()
    }

    var actionListener: ActionListener? = null
    var hapticsEnabled: Boolean = true
    var mouseSensitivity: Float = 1.6f
    var controlScale: Float = 1.0f
    var iconScale: Float = 1.0f

    private data class ActBtn(
        val id: String,
        val label: String,
        val sub: String,
        val kind: String, // "key" | "mouse" | "type" | "sprint_lock" | "ads_lock"
        val binding: String,
        val icon: String = "",
        val accent: Int = Color.WHITE,
        val rect: RectF = RectF()
    )

    private val buttons = ArrayList<ActBtn>()
    private val pointerBtns = HashMap<Int, ActBtn>()
    private val activeKeyCounts = HashMap<String, Int>()
    private val activeMoveKeys = HashSet<String>()

    private var sprintLocked = false
    private var adsLocked = false

    // Left WASD Movement Joystick
    private var stickCx = 0f
    private var stickCy = 0f
    private var stickR = 0f
    private var stickPointerId = MotionEvent.INVALID_POINTER_ID
    private var stickKnobX = 0f
    private var stickKnobY = 0f

    // Center Aim / Look Trackpad
    private val trackpadRect = RectF()
    private val trackpadPointers = LinkedHashMap<Int, Pair<Float, Float>>()
    private var padDownTime = 0L
    private var padMovedDist = 0f
    private var maxPadFingers = 0

    // Hold-and-drag aim on FIRE and ADS
    private var firePointerId = MotionEvent.INVALID_POINTER_ID
    private var fireLastX = 0f
    private var fireLastY = 0f
    private var fireOffX = 0f
    private var fireOffY = 0f

    private var adsPointerId = MotionEvent.INVALID_POINTER_ID
    private var adsLastX = 0f
    private var adsLastY = 0f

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
        buttons.clear()
        val sc = controlScale.coerceIn(0.80f, 1.20f)
        val pad = min(w, h) * 0.028f

        // ==== TOP SYSTEM & WEAPON BAR ====
        val topH = h * 0.080f
        val topY = pad * 0.50f
        val topGap = w * 0.008f
        val escGap = w * 0.024f

        val topItems = listOf(
            Triple("esc", "PAUSE", "ESC") to Color.parseColor("#F87171"),
            Triple("m", "MAP", "M") to Color.parseColor("#38BDF8"),
            Triple("tab", "WHEEL", "TAB") to Color.parseColor("#60A5FA"),
            Triple("1", "1", "WPN") to Color.WHITE,
            Triple("2", "2", "WPN") to Color.WHITE,
            Triple("3", "3", "WPN") to Color.WHITE,
            Triple("4", "4", "WPN") to Color.WHITE,
            Triple("type", "TYPE", "CHAT") to Color.parseColor("#A1A1AA"),
            Triple("enter", "OK", "ENTER") to Color.parseColor("#4ADE80")
        )
        val tw = (w - pad * 2f - topGap * (topItems.size - 2) - escGap) / topItems.size
        var cx = pad
        topItems.forEachIndexed { idx, (meta, col) ->
            val (key, label, sub) = meta
            buttons.add(
                ActBtn(
                    id = "top_$key", label = label, sub = sub,
                    kind = if (key == "type") "type" else "key",
                    binding = key, accent = col,
                    rect = RectF(cx, topY, cx + tw, topY + topH)
                )
            )
            cx += tw + if (idx == 0) escGap else topGap
        }

        val bodyTop = topY + topH + pad * 0.72f
        val bodyBottom = h - pad
        val bodyH = bodyBottom - bodyTop
        val bodyMidY = (bodyTop + bodyBottom) * 0.5f

        // ==== LEFT CLUSTER: COVER / CTRL / CROUCH + SPRINT LOCK + WASD JOYSTICK ====
        val leftColW = (w * 0.078f).coerceIn(dp * 58f, dp * 86f)
        val colGap = dp * 8f
        val lPillH = ((bodyH - colGap * 3f) / 4f).coerceAtMost(h * 0.145f)
        val lStackH = lPillH * 4f + colGap * 3f
        var ly = bodyMidY - lStackH * 0.5f

        buttons.add(
            ActBtn("sprint_lock", "SPRINT", "SHIFT", "sprint_lock", "shift", accent = Color.parseColor("#FB923C"),
                rect = RectF(pad, ly, pad + leftColW, ly + lPillH))
        )
        ly += lPillH + colGap
        buttons.add(
            ActBtn("cover", "COVER", "Q", "key", "q", accent = Color.parseColor("#60A5FA"),
                rect = RectF(pad, ly, pad + leftColW, ly + lPillH))
        )
        ly += lPillH + colGap
        buttons.add(
            ActBtn("ctrl", "STEALTH", "CTRL", "key", "ctrl", accent = Color.parseColor("#A1A1AA"),
                rect = RectF(pad, ly, pad + leftColW, ly + lPillH))
        )
        ly += lPillH + colGap
        buttons.add(
            ActBtn("crouch", "CROUCH", "C", "key", "c", accent = Color.parseColor("#4ADE80"),
                rect = RectF(pad, ly, pad + leftColW, ly + lPillH))
        )

        stickR = (min(w * 0.090f, h * 0.185f) * sc).coerceAtMost(min(w * 0.100f, h * 0.205f))
        stickCx = pad + leftColW + dp * 16f + stickR
        stickCy = bodyMidY + h * 0.04f
        val leftZoneEnd = stickCx + stickR + dp * 12f

        // ==== RIGHT CLUSTER: R / F / E  +  BIG ADS / FIRE  +  JUMP / NADE / MELEE ====
        val rightW = (w * 0.315f).coerceIn(w * 0.28f, w * 0.34f)
        val rightStart = w - pad - rightW
        val rGap = dp * 10f

        // Row A: RELOAD (R) | CAR/USE (F) | INTERACT (E)
        val r1H = (bodyH * 0.145f).coerceAtMost(dp * 58f)
        val r1W = (rightW - rGap * 2f) / 3f
        val r1Y = bodyTop + dp * 4f
        buttons.add(
            ActBtn("reload", "RELOAD", "R", "key", "r", icon = "reset", accent = Color.parseColor("#FACC15"),
                rect = RectF(rightStart, r1Y, rightStart + r1W, r1Y + r1H))
        )
        buttons.add(
            ActBtn("car", "CAR/USE", "F", "key", "f", accent = Color.parseColor("#4ADE80"),
                rect = RectF(rightStart + r1W + rGap, r1Y, rightStart + r1W * 2f + rGap, r1Y + r1H))
        )
        buttons.add(
            ActBtn("use", "USE", "E", "key", "e", accent = Color.parseColor("#38BDF8"),
                rect = RectF(rightStart + r1W * 2f + rGap * 2f, r1Y, w - pad, r1Y + r1H))
        )

        // Row C (Bottom): JUMP (SPACE) | NADE (G) | MELEE (V)
        val r3H = (bodyH * 0.175f).coerceAtMost(dp * 68f)
        val r3Y = bodyBottom - r3H
        val jumpW = rightW * 0.42f
        val smW = (rightW - jumpW - rGap * 2f) * 0.5f
        buttons.add(
            ActBtn("jump", "JUMP", "SPACE", "key", "space", accent = Color.WHITE,
                rect = RectF(rightStart, r3Y, rightStart + jumpW, bodyBottom))
        )
        buttons.add(
            ActBtn("nade", "NADE", "G", "key", "g", icon = "flame", accent = Color.parseColor("#FB923C"),
                rect = RectF(rightStart + jumpW + rGap, r3Y, rightStart + jumpW + rGap + smW, bodyBottom))
        )
        buttons.add(
            ActBtn("melee", "MELEE", "V", "key", "v", icon = "punch", accent = Color.parseColor("#C084FC"),
                rect = RectF(rightStart + jumpW + rGap * 2f + smW, r3Y, w - pad, bodyBottom))
        )

        // Row B (Middle): Giant ADS (Mouse Right + ADS Lock pill above) + Giant FIRE (Mouse Left)
        val midTop = r1Y + r1H + rGap * 1.4f
        val midBot = r3Y - rGap * 1.4f
        val midH = (midBot - midTop).coerceAtLeast(dp * 80f)
        val adsW = rightW * 0.42f
        val fireW = rightW - adsW - rGap * 1.2f
        val adsLockH = (midH * 0.22f).coerceIn(dp * 22f, dp * 30f)

        buttons.add(
            ActBtn("ads_lock", "SCOPE LOCK", "", "ads_lock", "right", accent = Color.parseColor("#38BDF8"),
                rect = RectF(rightStart, midTop, rightStart + adsW, midTop + adsLockH))
        )
        buttons.add(
            ActBtn("ads", "ADS / AIM", "RMB", "mouse", "right", icon = "eye", accent = Color.parseColor("#38BDF8"),
                rect = RectF(rightStart, midTop + adsLockH + rGap * 0.7f, rightStart + adsW, midBot))
        )
        buttons.add(
            ActBtn("fire", "FIRE", "HOLD • AIM", "mouse", "left", icon = "target", accent = Color.parseColor("#F87171"),
                rect = RectF(rightStart + adsW + rGap * 1.2f, midTop, w - pad, midBot))
        )

        // ==== CENTER: MASSIVE AIM / LOOK TRACKPAD ====
        val padLeft = leftZoneEnd + pad * 0.6f
        val padRight = rightStart - pad * 0.8f
        if (padRight - padLeft > dp * 90f) {
            trackpadRect.set(padLeft, bodyTop + dp * 4f, padRight, bodyBottom)
        } else {
            trackpadRect.setEmpty()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        // Massive center AIM / LOOK glass trackpad
        if (!trackpadRect.isEmpty) {
            val active = trackpadPointers.isNotEmpty()
            val rad = 18f * dp
            fillPaint.color = Color.parseColor("#08080B")
            canvas.drawRoundRect(trackpadRect, rad, rad, fillPaint)
            fillPaint.color = Color.parseColor("#1D1D24")
            for (c in 1..4) {
                val dx = trackpadRect.left + trackpadRect.width() * (c / 5f)
                for (r in 1..4) {
                    val dy = trackpadRect.top + trackpadRect.height() * (r / 5f)
                    canvas.drawCircle(dx, dy, 1.4f * dp, fillPaint)
                }
            }
            for (pt in trackpadPointers.values) {
                fillPaint.color = Color.argb(40, 255, 255, 255)
                canvas.drawCircle(pt.first, pt.second, 24f * dp, fillPaint)
                strokePaint.strokeWidth = 1.2f * dp
                strokePaint.color = Color.argb(145, 255, 255, 255)
                canvas.drawCircle(pt.first, pt.second, 24f * dp, strokePaint)
            }
            strokePaint.strokeWidth = (if (active) 1.5f else 1f) * dp
            strokePaint.color = if (active) Color.parseColor("#52525B") else Color.parseColor("#24242C")
            canvas.drawRoundRect(trackpadRect, rad, rad, strokePaint)
            subPaint.textSize = 9.5f * dp
            subPaint.color = Color.parseColor("#52525B")
            canvas.drawText("AIM / LOOK  •  2-FINGER SCROLL = WEAPON", trackpadRect.centerX(), trackpadRect.bottom - 10f * dp, subPaint)
        }

        // Left WASD Movement Joystick
        drawMoveStick(canvas)

        // Draw all Rounded-Square 3D Xbox Action Buttons
        val activeIds = pointerBtns.values.map { it.id }.toHashSet()
        for (b in buttons) {
            val isPressed = b.id in activeIds ||
                (b.id == "sprint_lock" && sprintLocked) ||
                (b.id == "ads_lock" && adsLocked) ||
                (b.id == "ads" && adsLocked)
            val corner = min(b.rect.width(), b.rect.height()) * (if (b.id == "fire" || b.id == "ads") 0.22f else 0.26f)
            Ui3D.drawXboxSquare3D(canvas, b.rect, corner, b.accent, isPressed, dp, fillPaint, strokePaint)

            // Hold-and-drag crosshair offset dot inside FIRE button
            if (b.id == "fire" && isPressed && (abs(fireOffX) > 4f || abs(fireOffY) > 4f)) {
                val ox = fireOffX.coerceIn(-b.rect.width() * 0.28f, b.rect.width() * 0.28f)
                val oy = fireOffY.coerceIn(-b.rect.height() * 0.28f, b.rect.height() * 0.28f)
                fillPaint.color = Color.argb(190, 255, 255, 255)
                canvas.drawCircle(b.rect.centerX() + ox, b.rect.centerY() + oy, 4.5f * dp, fillPaint)
            }

            val tint = if (isPressed) Color.BLACK else b.accent
            val yOff = if (isPressed) 1.8f * dp else -0.4f * dp
            val labelText = when {
                b.id == "sprint_lock" && sprintLocked -> "RUNNING"
                b.id == "ads_lock" && adsLocked -> "LOCKED"
                else -> b.label
            }

            if (b.icon.isNotEmpty() && (b.id == "fire" || b.id == "ads")) {
                val iSize = (min(b.rect.width(), b.rect.height()) * 0.36f * iconScale).coerceAtMost(min(b.rect.width(), b.rect.height()) * 0.44f)
                Ui3D.drawIcon(canvas, b.icon, b.rect.centerX(), b.rect.centerY() - b.rect.height() * 0.14f + yOff, iSize, tint, iconPaint)
                textPaint.textSize = min(b.rect.width() * 0.16f, b.rect.height() * 0.15f)
                textPaint.color = if (isPressed) Color.BLACK else Color.WHITE
                canvas.drawText(labelText, b.rect.centerX(), b.rect.centerY() + b.rect.height() * 0.24f + yOff, textPaint)
                if (b.sub.isNotEmpty()) {
                    subPaint.textSize = min(b.rect.height() * 0.095f, 10.5f * dp)
                    subPaint.color = if (isPressed) Color.parseColor("#171717") else Color.parseColor("#9A9AA2")
                    canvas.drawText(b.sub, b.rect.centerX(), b.rect.centerY() + b.rect.height() * 0.37f + yOff, subPaint)
                }
            } else if (b.icon.isNotEmpty()) {
                // Clean centered vertical stack: crisp icon -> bold label -> tiny key hint
                val maxIcon = min(b.rect.height() * 0.34f, b.rect.width() * 0.28f)
                val iSize = (maxIcon * iconScale).coerceAtMost(min(b.rect.height() * 0.38f, b.rect.width() * 0.32f))
                val hasSub = b.sub.isNotEmpty()
                val iconY = b.rect.centerY() - b.rect.height() * (if (hasSub) 0.20f else 0.14f) + yOff
                Ui3D.drawIcon(canvas, b.icon, b.rect.centerX(), iconY, iSize, tint, iconPaint)

                var ts = min(b.rect.height() * 0.22f, b.rect.width() * 0.20f) * iconScale.coerceIn(0.85f, 1.12f)
                textPaint.textSize = ts
                val maxW = b.rect.width() * 0.78f
                val tw = textPaint.measureText(labelText)
                if (tw > maxW && tw > 0f) {
                    ts *= maxW / tw
                    textPaint.textSize = ts
                }
                textPaint.color = tint
                val labelY = b.rect.centerY() + b.rect.height() * (if (hasSub) 0.14f else 0.22f) + yOff
                canvas.drawText(labelText, b.rect.centerX(), labelY, textPaint)
                if (hasSub) {
                    subPaint.textSize = min(b.rect.height() * 0.16f, 9f * dp)
                    subPaint.color = if (isPressed) Color.parseColor("#171717") else Color.parseColor("#8A8A93")
                    canvas.drawText(b.sub, b.rect.centerX(), b.rect.bottom - 5.5f * dp + yOff, subPaint)
                }
            } else {
                var ts = min(b.rect.height() * 0.30f, b.rect.width() * 0.20f) * iconScale.coerceIn(0.85f, 1.15f)
                textPaint.textSize = ts
                val maxW = b.rect.width() * 0.76f
                val tw = textPaint.measureText(labelText)
                if (tw > maxW && tw > 0f) {
                    ts *= maxW / tw
                    textPaint.textSize = ts
                }
                textPaint.color = tint
                val ty = if (b.sub.isNotEmpty()) b.rect.centerY() - 1.5f * dp + yOff
                         else b.rect.centerY() + textPaint.textSize * 0.34f + yOff
                canvas.drawText(labelText, b.rect.centerX(), ty, textPaint)
                if (b.sub.isNotEmpty()) {
                    subPaint.textSize = min(b.rect.height() * 0.18f, 9.5f * dp)
                    subPaint.color = if (isPressed) Color.parseColor("#171717") else Color.parseColor("#8A8A93")
                    canvas.drawText(b.sub, b.rect.centerX(), b.rect.bottom - 5.5f * dp + yOff, subPaint)
                }
            }
        }
    }

    private fun drawMoveStick(canvas: Canvas) {
        val active = stickPointerId != MotionEvent.INVALID_POINTER_ID
        fillPaint.shader = RadialGradient(
            stickCx, stickCy, stickR,
            Color.parseColor("#08080B"), Color.parseColor("#18181E"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(stickCx, stickCy, stickR, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = (if (active) 2f else 1.2f) * dp
        strokePaint.color = if (active) Color.parseColor("#52525B") else Color.parseColor("#2A2A32")
        canvas.drawCircle(stickCx, stickCy, stickR, strokePaint)

        // Subtle W/A/S/D labels on the rim
        subPaint.textSize = 9.5f * dp
        subPaint.color = if ("w" in activeMoveKeys) Color.WHITE else Color.parseColor("#52525B")
        canvas.drawText("W", stickCx, stickCy - stickR + 14f * dp, subPaint)
        subPaint.color = if ("s" in activeMoveKeys) Color.WHITE else Color.parseColor("#52525B")
        canvas.drawText("S", stickCx, stickCy + stickR - 6f * dp, subPaint)
        subPaint.color = if ("a" in activeMoveKeys) Color.WHITE else Color.parseColor("#52525B")
        canvas.drawText("A", stickCx - stickR + 12f * dp, stickCy + 3.5f * dp, subPaint)
        subPaint.color = if ("d" in activeMoveKeys) Color.WHITE else Color.parseColor("#52525B")
        canvas.drawText("D", stickCx + stickR - 12f * dp, stickCy + 3.5f * dp, subPaint)

        val kx = stickCx + stickKnobX * stickR * 0.56f
        val ky = stickCy + stickKnobY * stickR * 0.56f
        val kr = stickR * 0.44f
        Ui3D.drawXboxButton3D(
            canvas, kx, ky, kr,
            if (sprintLocked && active) Color.parseColor("#FB923C") else Color.WHITE,
            pressed = active, dp = dp, fillPaint = fillPaint, strokePaint = strokePaint
        )
        subPaint.textSize = 10f * dp
        subPaint.color = if (active) Color.BLACK else Color.parseColor("#8A8A93")
        canvas.drawText("MOVE", kx, ky + 3.5f * dp, subPaint)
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

    private fun setSprintLock(locked: Boolean) {
        if (sprintLocked == locked) return
        sprintLocked = locked
        emitKeyCounted("shift", locked)
        Haptics.doublePulse(context, hapticsEnabled)
    }

    private fun setAdsLock(locked: Boolean) {
        if (adsLocked == locked) return
        adsLocked = locked
        actionListener?.onMouseButton("right", locked)
        Haptics.doublePulse(context, hapticsEnabled)
    }

    private fun updateMoveStick(x: Float, y: Float) {
        val dx = x - stickCx
        val dy = y - stickCy
        val dist = hypot(dx, dy)
        val clamped = min(dist, stickR)
        if (dist > 0.1f) {
            stickKnobX = (dx / dist) * (clamped / stickR)
            stickKnobY = (dy / dist) * (clamped / stickR)
        } else {
            stickKnobX = 0f
            stickKnobY = 0f
        }

        val desired = HashSet<String>()
        if (dist > stickR * 0.18f) {
            val ang = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
            if (ang in -65.0..65.0) desired.add("d")
            if (ang >= 115.0 || ang <= -115.0) desired.add("a")
            if (ang in 25.0..155.0) desired.add("w")
            if (ang in -155.0..-25.0) desired.add("s")
        }
        for (k in desired - activeMoveKeys) emitKeyCounted(k, true)
        for (k in activeMoveKeys - desired) emitKeyCounted(k, false)
        activeMoveKeys.clear()
        activeMoveKeys.addAll(desired)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)

                val hit = buttons.firstOrNull {
                    x >= it.rect.left - 4f && x <= it.rect.right + 4f &&
                        y >= it.rect.top - 4f && y <= it.rect.bottom + 4f
                }
                if (hit != null) {
                    pointerBtns[pid] = hit
                    when (hit.kind) {
                        "sprint_lock" -> setSprintLock(!sprintLocked)
                        "ads_lock" -> setAdsLock(!adsLocked)
                        "type" -> {
                            Haptics.click(context, hapticsEnabled)
                            actionListener?.onRequestTypeText()
                        }
                        "mouse" -> {
                            if (hit.id == "fire") {
                                firePointerId = pid
                                fireLastX = x
                                fireLastY = y
                                fireOffX = 0f
                                fireOffY = 0f
                                Haptics.startFireLoop(context, hapticsEnabled)
                            } else if (hit.id == "ads") {
                                adsPointerId = pid
                                adsLastX = x
                                adsLastY = y
                                Haptics.click(context, hapticsEnabled)
                            }
                            if (!(hit.id == "ads" && adsLocked)) {
                                actionListener?.onMouseButton(hit.binding, true)
                            }
                        }
                        "key" -> {
                            if (hit.id == "melee" || hit.id == "nade") Haptics.heavy(context, hapticsEnabled)
                            else Haptics.click(context, hapticsEnabled)
                            emitKeyCounted(hit.binding, true)
                        }
                    }
                } else if (stickPointerId == MotionEvent.INVALID_POINTER_ID &&
                    hypot(x - stickCx, y - stickCy) <= stickR * 1.40f
                ) {
                    stickPointerId = pid
                    updateMoveStick(x, y)
                    Haptics.click(context, hapticsEnabled)
                } else if (!trackpadRect.isEmpty && trackpadRect.contains(x, y)) {
                    if (trackpadPointers.isEmpty()) {
                        padDownTime = System.currentTimeMillis()
                        padMovedDist = 0f
                        maxPadFingers = 1
                    } else {
                        maxPadFingers = maxOf(maxPadFingers, trackpadPointers.size + 1)
                    }
                    trackpadPointers[pid] = x to y
                }
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    when (pid) {
                        stickPointerId -> updateMoveStick(event.getX(i), event.getY(i))
                        firePointerId -> {
                            val nx = event.getX(i)
                            val ny = event.getY(i)
                            val dx = nx - fireLastX
                            val dy = ny - fireLastY
                            fireLastX = nx
                            fireLastY = ny
                            fireOffX += dx
                            fireOffY += dy
                            if (hypot(dx, dy) > 0.25f) {
                                actionListener?.onMouseMove(dx * mouseSensitivity, dy * mouseSensitivity)
                            }
                        }
                        adsPointerId -> {
                            val nx = event.getX(i)
                            val ny = event.getY(i)
                            val dx = nx - adsLastX
                            val dy = ny - adsLastY
                            adsLastX = nx
                            adsLastY = ny
                            if (hypot(dx, dy) > 0.25f) {
                                actionListener?.onMouseMove(dx * mouseSensitivity * 0.72f, dy * mouseSensitivity * 0.72f)
                            }
                        }
                    }
                }

                if (trackpadPointers.size == 1) {
                    val entry = trackpadPointers.entries.first()
                    val pIdx = event.findPointerIndex(entry.key)
                    if (pIdx >= 0) {
                        val nx = event.getX(pIdx)
                        val ny = event.getY(pIdx)
                        val dx = nx - entry.value.first
                        val dy = ny - entry.value.second
                        padMovedDist += hypot(dx, dy)
                        trackpadPointers[entry.key] = nx to ny
                        if (hypot(dx, dy) > 0.2f) {
                            actionListener?.onMouseMove(dx * mouseSensitivity, dy * mouseSensitivity)
                        }
                    }
                } else if (trackpadPointers.size >= 2) {
                    var avgDy = 0f
                    var cnt = 0
                    for (pid in trackpadPointers.keys.toList()) {
                        val pIdx = event.findPointerIndex(pid)
                        if (pIdx >= 0) {
                            val nx = event.getX(pIdx)
                            val ny = event.getY(pIdx)
                            val old = trackpadPointers[pid]!!
                            val dy = ny - old.second
                            padMovedDist += hypot(nx - old.first, dy)
                            avgDy += dy
                            cnt++
                            trackpadPointers[pid] = nx to ny
                        }
                    }
                    if (cnt > 0 && abs(avgDy / cnt) > 0.5f) {
                        actionListener?.onMouseScroll(-(avgDy / cnt) * 0.05f)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(idx)
                when (pid) {
                    stickPointerId -> {
                        stickPointerId = MotionEvent.INVALID_POINTER_ID
                        stickKnobX = 0f
                        stickKnobY = 0f
                        for (k in activeMoveKeys) emitKeyCounted(k, false)
                        activeMoveKeys.clear()
                    }
                    firePointerId -> {
                        firePointerId = MotionEvent.INVALID_POINTER_ID
                        fireOffX = 0f
                        fireOffY = 0f
                        Haptics.stopLoop(context)
                        pointerBtns.remove(pid)?.let { actionListener?.onMouseButton(it.binding, false) }
                    }
                    adsPointerId -> {
                        adsPointerId = MotionEvent.INVALID_POINTER_ID
                        pointerBtns.remove(pid)?.let {
                            if (!adsLocked) actionListener?.onMouseButton(it.binding, false)
                        }
                    }
                    else -> {
                        val rel = pointerBtns.remove(pid)
                        if (rel != null) {
                            if (rel.kind == "key") emitKeyCounted(rel.binding, false)
                        } else if (trackpadPointers.remove(pid) != null && trackpadPointers.isEmpty()) {
                            val dt = System.currentTimeMillis() - padDownTime
                            if (dt < 220L && padMovedDist < 22f) {
                                val btnName = if (maxPadFingers >= 2) "right" else "left"
                                actionListener?.onMouseButton(btnName, true)
                                actionListener?.onMouseButton(btnName, false)
                                Haptics.click(context, hapticsEnabled)
                            }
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
        if (adsLocked) {
            adsLocked = false
            actionListener?.onMouseButton("right", false)
        }
        sprintLocked = false
        stickPointerId = MotionEvent.INVALID_POINTER_ID
        stickKnobX = 0f
        stickKnobY = 0f
        firePointerId = MotionEvent.INVALID_POINTER_ID
        adsPointerId = MotionEvent.INVALID_POINTER_ID
        fireOffX = 0f
        fireOffY = 0f
        trackpadPointers.clear()
        for (b in pointerBtns.values) {
            if (b.kind == "mouse") actionListener?.onMouseButton(b.binding, false)
        }
        pointerBtns.clear()
        for (k in activeKeyCounts.keys.toList()) {
            actionListener?.onKey(k, false)
        }
        activeKeyCounts.clear()
        activeMoveKeys.clear()
        invalidate()
    }
}
