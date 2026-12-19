// From Uiverse.io by Yaya12085 - https://uiverse.io/Yaya12085/lovely-firefox-94
// MIT License, Copyright (c) Yaya12085 (Yaya Mohamed)

package com.pocketpad.controller

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Checkable
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Native Android Canvas port of the Uiverse.io tactile metallic Wi-Fi switch by Yaya12085.
 * Includes crisp pulsing electric-blue halo when connected and mis-click protection
 * (requires long-press when checked/connected so accidental taps never interrupt gameplay).
 */
class UiverseWifiSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), Checkable {

    private var checked = false
    private var pulseFraction = 0f
    private var pulseAnimator: ValueAnimator? = null
    private var isTouching = false
    private var longPressTriggered = false
    private val longPressDelayMs = 500L

    var onToggleRequested: (() -> Unit)? = null
    var onLockedTapHint: (() -> Unit)? = null

    private val longPressRunnable = Runnable {
        if (isTouching && checked) {
            longPressTriggered = true
            onToggleRequested?.invoke()
            invalidate()
        }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bevelArcRect = RectF()
    private val waveRect = RectF()

    private fun startPulse() {
        if (pulseAnimator != null) return
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                pulseFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseFraction = 0f
    }

    override fun setChecked(value: Boolean) {
        if (checked == value) return
        checked = value
        if (checked && isAttachedToWindow) startPulse() else stopPulse()
        invalidate()
    }

    override fun isChecked(): Boolean = checked

    override fun toggle() {
        setChecked(!checked)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (checked) startPulse()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(longPressRunnable)
        stopPulse()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                longPressTriggered = false
                if (checked) {
                    removeCallbacks(longPressRunnable)
                    postDelayed(longPressRunnable, longPressDelayMs)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                val wasLong = longPressTriggered
                isTouching = false
                longPressTriggered = false
                if (!checked) {
                    onToggleRequested?.invoke()
                } else if (!wasLong) {
                    onLockedTapHint?.invoke()
                }
                performClick()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                isTouching = false
                longPressTriggered = false
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width * 0.5f
        val cy = height * 0.5f

        val haloR = size * 0.42f
        val btnR = size * 0.365f

        // Soft pulsing electric-blue outer glow when connected
        if (checked) {
            val glowAlpha = (45 + 65 * pulseFraction).toInt().coerceIn(0, 255)
            fillPaint.shader = RadialGradient(
                cx, cy, size * 0.50f,
                intArrayOf(Color.argb(glowAlpha, 77, 124, 255), Color.argb(0, 77, 124, 255)),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, size * 0.50f, fillPaint)
            fillPaint.shader = null
        }

        // 1. ::before outer raised metallic ring (145deg gradient #262626 -> #606060)
        val dx = (cos(Math.toRadians(55.0)) * haloR).toFloat()
        val dy = (sin(Math.toRadians(55.0)) * haloR).toFloat()
        fillPaint.shader = LinearGradient(
            cx - dx, cy - dy, cx + dx, cy + dy,
            Color.parseColor("#262626"), Color.parseColor("#606060"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, haloR, fillPaint)
        fillPaint.shader = null

        // Outer subtle rim highlight so ring reads crisply on pure OLED black
        strokePaint.strokeWidth = (size * 0.025f).coerceAtLeast(1f)
        strokePaint.color = if (checked) Color.argb(115, 77, 124, 255) else Color.parseColor("#383842")
        canvas.drawCircle(cx, cy, haloR, strokePaint)

        // 2. Main button face (145deg linear gradient #171717 -> #444245)
        val bdx = (cos(Math.toRadians(55.0)) * btnR).toFloat()
        val bdy = (sin(Math.toRadians(55.0)) * btnR).toFloat()
        fillPaint.shader = LinearGradient(
            cx - bdx, cy - bdy, cx + bdx, cy + bdy,
            if (isTouching) Color.parseColor("#111114") else Color.parseColor("#171717"),
            if (isTouching) Color.parseColor("#2E2E33") else Color.parseColor("#444245"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, btnR, fillPaint)
        fillPaint.shader = null

        // 3. Inset bevel arcs (flips when checked: #7d7c7e/#1c1c1c -> #1c1c1c/#5e5e5e)
        val borderW = (size * 0.056f).coerceAtLeast(1.8f)
        val insetR = btnR - borderW * 0.68f
        bevelArcRect.set(cx - insetR, cy - insetR, cx + insetR, cy + insetR)
        strokePaint.strokeWidth = (size * 0.032f).coerceAtLeast(1.2f)

        strokePaint.color = if (checked || isTouching) Color.parseColor("#1C1C1C") else Color.parseColor("#7D7C7E")
        canvas.drawArc(bevelArcRect, 135f, 180f, false, strokePaint)
        strokePaint.color = if (checked || isTouching) Color.parseColor("#5E5E5E") else Color.parseColor("#1C1C1C")
        canvas.drawArc(bevelArcRect, 315f, 180f, false, strokePaint)

        // 4. Outer border (#090909 unchecked; pulsing electric blue rgba(77,124,255) checked)
        strokePaint.strokeWidth = borderW
        strokePaint.color = if (checked) {
            val alpha = (0.38f + 0.44f * pulseFraction) * 255f
            Color.argb(alpha.toInt().coerceIn(0, 255), 77, 124, 255)
        } else {
            Color.parseColor("#090909")
        }
        canvas.drawCircle(cx, cy, btnR, strokePaint)

        // 5. Crisp centered Wi-Fi icon (#a5a5a5 unchecked; pulsing rgb(77,124,255) checked)
        val iconColor = if (checked) {
            val alpha = (0.642f + (1.0f - 0.642f) * pulseFraction) * 255f
            Color.argb(alpha.toInt().coerceIn(0, 255), 77, 124, 255)
        } else {
            Color.parseColor("#A5A5A5")
        }
        val isz = btnR * 1.18f
        val baseY = cy + isz * 0.30f
        iconPaint.color = iconColor
        iconPaint.strokeWidth = (isz * 0.125f).coerceAtLeast(1.5f)

        val r3 = isz * 0.56f
        waveRect.set(cx - r3, baseY - r3, cx + r3, baseY + r3)
        canvas.drawArc(waveRect, -135f, 90f, false, iconPaint)

        val r2 = isz * 0.37f
        waveRect.set(cx - r2, baseY - r2, cx + r2, baseY + r2)
        canvas.drawArc(waveRect, -135f, 90f, false, iconPaint)

        val r1 = isz * 0.185f
        waveRect.set(cx - r1, baseY - r1, cx + r1, baseY + r1)
        canvas.drawArc(waveRect, -135f, 90f, false, iconPaint)

        dotPaint.color = iconColor
        canvas.drawCircle(cx, baseY + isz * 0.02f, (isz * 0.080f).coerceAtLeast(1.4f), dotPaint)
    }
}
