package com.pocketpad.controller

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-black OLED 3D tactile drawing primitives & crisp vector icons.
 * Renders glossy domes, beveled mechanical keycaps, recessed wells, and specular sheen.
 */
object Ui3D {

    fun drawDomeCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        accent: Int,
        pressed: Boolean,
        dp: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        coloredIdleRim: Boolean = true
    ) {
        val r = if (pressed) radius * 0.94f else radius
        val dropY = if (pressed) 1f * dp else 4f * dp

        // Outer soft contact shadow / active glow
        if (pressed) {
            fillPaint.shader = RadialGradient(
                cx, cy, r * 1.42f,
                intArrayOf(
                    Color.argb(125, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent))
                ),
                floatArrayOf(0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r * 1.42f, fillPaint)
            fillPaint.shader = null
        } else {
            // Beveled dark skirt shadow for 3D height
            fillPaint.color = Color.parseColor("#050505")
            canvas.drawCircle(cx, cy + dropY, r * 1.03f, fillPaint)
            strokePaint.strokeWidth = 2f * dp
            strokePaint.color = Color.parseColor("#1A1A1A")
            canvas.drawCircle(cx, cy + dropY * 0.65f, r, strokePaint)
        }

        // Main 3D dome radial gradient
        val topColor: Int
        val midColor: Int
        val botColor: Int
        if (pressed) {
            topColor = blendColor(accent, Color.WHITE, 0.42f)
            midColor = accent
            botColor = blendColor(accent, Color.BLACK, 0.35f)
        } else {
            topColor = Color.parseColor("#2E2E32")
            midColor = Color.parseColor("#18181B")
            botColor = Color.parseColor("#0A0A0C")
        }

        fillPaint.shader = RadialGradient(
            cx - r * 0.28f, cy - r * 0.34f, r * 1.45f,
            intArrayOf(topColor, midColor, botColor),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.shader = null

        // Glossy top crescent specular reflection
        val specTop = cy - r * 0.90f
        val specBot = cy - r * 0.08f
        fillPaint.shader = LinearGradient(
            cx, specTop, cx, specBot,
            Color.argb(if (pressed) 135 else 68, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(cx - r * 0.68f, specTop, cx + r * 0.68f, specBot, fillPaint)
        fillPaint.shader = null

        // Crisp metallic / colored bevel rim
        strokePaint.strokeWidth = (if (pressed) 1.8f else 1.3f) * dp
        strokePaint.color = when {
            pressed -> blendColor(accent, Color.WHITE, 0.35f)
            coloredIdleRim -> Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
            else -> Color.parseColor("#3F3F46")
        }
        canvas.drawCircle(cx, cy, r, strokePaint)

        // Subtle inner machined lip
        strokePaint.strokeWidth = 0.8f * dp
        strokePaint.color = Color.argb(if (pressed) 90 else 35, 255, 255, 255)
        canvas.drawCircle(cx, cy, r * 0.84f, strokePaint)
    }

    fun drawKeycap3D(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        accent: Int,
        pressed: Boolean,
        dp: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        highlighted: Boolean = false
    ) {
        val lipDepth = if (pressed) 1.2f * dp else 4.2f * dp

        // Active glow halo
        if (pressed) {
            strokePaint.strokeWidth = 7f * dp
            strokePaint.color = Color.argb(65, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, strokePaint)
        } else {
            // 3D extruded bottom skirt
            fillPaint.color = Color.parseColor("#08080A")
            val skirt = RectF(rect.left, rect.top + lipDepth, rect.right, rect.bottom + lipDepth)
            canvas.drawRoundRect(skirt, cornerRadius, cornerRadius, fillPaint)
            strokePaint.strokeWidth = 1f * dp
            strokePaint.color = Color.parseColor("#1D1D20")
            canvas.drawRoundRect(skirt, cornerRadius, cornerRadius, strokePaint)
        }

        val face = RectF(
            rect.left,
            rect.top + (if (pressed) 2.2f * dp else 0f),
            rect.right,
            rect.bottom + (if (pressed) 2.2f * dp else 0f)
        )

        // Top sculpted metallic gradient
        val topCol = when {
            pressed -> blendColor(accent, Color.WHITE, 0.35f)
            highlighted -> Color.parseColor("#2A2A2E")
            else -> Color.parseColor("#202024")
        }
        val botCol = when {
            pressed -> blendColor(accent, Color.BLACK, 0.25f)
            highlighted -> Color.parseColor("#131316")
            else -> Color.parseColor("#0E0E11")
        }
        fillPaint.shader = LinearGradient(
            face.centerX(), face.top, face.centerX(), face.bottom,
            topCol, botCol, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(face, cornerRadius, cornerRadius, fillPaint)
        fillPaint.shader = null

        // Top specular glass highlight band
        fillPaint.shader = LinearGradient(
            face.centerX(), face.top + 1.5f * dp,
            face.centerX(), face.top + face.height() * 0.44f,
            Color.argb(if (pressed) 120 else 48, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(
            face.left + 2f * dp,
            face.top + 1.5f * dp,
            face.right - 2f * dp,
            face.top + face.height() * 0.44f,
            cornerRadius * 0.8f,
            cornerRadius * 0.8f,
            fillPaint
        )
        fillPaint.shader = null

        // Outer crisp bevel edge
        strokePaint.strokeWidth = (if (pressed) 1.5f else 1f) * dp
        strokePaint.color = when {
            pressed -> blendColor(accent, Color.WHITE, 0.4f)
            highlighted -> Color.parseColor("#47474F")
            else -> Color.parseColor("#2C2C32")
        }
        canvas.drawRoundRect(face, cornerRadius, cornerRadius, strokePaint)
    }

    /**
     * Xbox Series / Elite-style circular 3D jewel button:
     * machined recessed socket well + deep obsidian convex glass dome + specular sheen + glowing inner accent ring.
     */
    fun drawXboxButton3D(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        accent: Int,
        pressed: Boolean,
        dp: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        locked: Boolean = false
    ) {
        val socketR = radius * 1.07f
        val active = pressed || locked

        // Outer ambient glow bloom when pressed/locked
        if (active) {
            fillPaint.shader = RadialGradient(
                cx, cy, radius * 1.48f,
                intArrayOf(
                    Color.argb(if (pressed) 135 else 95, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent))
                ),
                floatArrayOf(0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius * 1.48f, fillPaint)
            fillPaint.shader = null
        }

        // 1. Machined recessed bezel socket well
        fillPaint.shader = RadialGradient(
            cx, cy + 2f * dp, socketR,
            intArrayOf(Color.parseColor("#040406"), Color.parseColor("#111115"), Color.parseColor("#23232A")),
            floatArrayOf(0.68f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, socketR, fillPaint)
        fillPaint.shader = null
        strokePaint.strokeWidth = 1.1f * dp
        strokePaint.color = if (active) Color.argb(175, Color.red(accent), Color.green(accent), Color.blue(accent))
                            else Color.parseColor("#2B2B33")
        canvas.drawCircle(cx, cy, socketR, strokePaint)

        // 2. Cap geometry (depresses slightly into socket when pressed)
        val r = if (pressed) radius * 0.92f else radius * 0.97f
        val capCy = cy + (if (pressed) 2.2f * dp else -0.8f * dp)

        // Bottom contact drop shadow inside socket
        if (!pressed) {
            fillPaint.color = Color.argb(215, 0, 0, 0)
            canvas.drawCircle(cx, capCy + 4.5f * dp, r * 1.01f, fillPaint)
        }

        // 3. Convex glossy acrylic cap body
        val topCol = when {
            pressed -> blendColor(accent, Color.WHITE, 0.44f)
            locked -> blendColor(accent, Color.WHITE, 0.22f)
            else -> Color.parseColor("#35353B")
        }
        val midCol = when {
            pressed -> accent
            locked -> blendColor(accent, Color.BLACK, 0.14f)
            else -> Color.parseColor("#151519")
        }
        val botCol = when {
            pressed -> blendColor(accent, Color.BLACK, 0.36f)
            locked -> blendColor(accent, Color.BLACK, 0.44f)
            else -> Color.parseColor("#070709")
        }
        fillPaint.shader = RadialGradient(
            cx - r * 0.22f, capCy - r * 0.38f, r * 1.48f,
            intArrayOf(topCol, midCol, botCol),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, capCy, r, fillPaint)
        fillPaint.shader = null

        // 4. Inner luminous Xbox-style accent ring
        strokePaint.strokeWidth = (if (active) 2.4f else 1.8f) * dp
        strokePaint.color = if (active) Color.argb(215, 255, 255, 255)
                            else Color.argb(190, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawCircle(cx, capCy, r * 0.88f, strokePaint)

        // 5. Primary curved glass crescent highlight (top)
        fillPaint.shader = LinearGradient(
            cx, capCy - r * 0.90f, cx, capCy - r * 0.04f,
            Color.argb(if (pressed) 155 else 92, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(cx - r * 0.66f, capCy - r * 0.88f, cx + r * 0.66f, capCy - r * 0.06f, fillPaint)
        fillPaint.shader = null

        // 6. Subtle bottom rim bounce reflection (3D polycarbonate depth)
        fillPaint.shader = LinearGradient(
            cx, capCy + r * 0.52f, cx, capCy + r * 0.94f,
            Color.argb(0, 255, 255, 255),
            Color.argb(if (active) 65 else 34, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(cx - r * 0.54f, capCy + r * 0.52f, cx + r * 0.54f, capCy + r * 0.94f, fillPaint)
        fillPaint.shader = null

        // 7. Outer crisp rim bevel
        strokePaint.strokeWidth = 1.2f * dp
        strokePaint.color = if (active) blendColor(accent, Color.WHITE, 0.45f)
                            else Color.parseColor("#474750")
        canvas.drawCircle(cx, capCy, r, strokePaint)
    }

    /**
     * Xbox-style glossy piano-black acrylic rounded-square 3D button (GameBanana wet-glass glow).
     */
    fun drawXboxSquare3D(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        accent: Int,
        pressed: Boolean,
        dp: Float,
        fillPaint: Paint,
        strokePaint: Paint
    ) {
        val hasColor = accent != Color.WHITE
        val ar = Color.red(accent)
        val ag = Color.green(accent)
        val ab = Color.blue(accent)

        val sock = RectF(rect.left - 3.6f * dp, rect.top - 3.6f * dp, rect.right + 3.6f * dp, rect.bottom + 3.6f * dp)
        val sockR = cornerRadius + 3.6f * dp

        // Ambient colored outer glow (subtle when idle, blazing when pressed)
        if (pressed || hasColor) {
            strokePaint.strokeWidth = (if (pressed) 12f else 5.5f) * dp
            strokePaint.color = Color.argb(if (pressed) 95 else 34, ar, ag, ab)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, strokePaint)
        }

        // 1. Deep piano-black machined socket well
        fillPaint.color = Color.parseColor("#020203")
        canvas.drawRoundRect(sock, sockR, sockR, fillPaint)
        strokePaint.strokeWidth = 1.25f * dp
        strokePaint.color = when {
            pressed -> Color.argb(215, ar, ag, ab)
            hasColor -> Color.argb(95, ar, ag, ab)
            else -> Color.parseColor("#2A2D38")
        }
        canvas.drawRoundRect(sock, sockR, sockR, strokePaint)

        // 2. Physical extruded bottom lip shadow
        if (!pressed) {
            fillPaint.color = Color.parseColor("#060608")
            val skirt = RectF(rect.left, rect.top + 4.4f * dp, rect.right, rect.bottom + 4.4f * dp)
            canvas.drawRoundRect(skirt, cornerRadius, cornerRadius, fillPaint)
        }

        val inset = if (pressed) 2.2f * dp else 0f
        val yShift = if (pressed) 2.2f * dp else -0.5f * dp
        val face = RectF(rect.left + inset, rect.top + inset + yShift, rect.right - inset, rect.bottom - inset + yShift)
        val cr = (cornerRadius - inset * 0.6f).coerceAtLeast(6f * dp)

        // 3. Jet-black glossy acrylic resin core (ultra-dark mirror finish!)
        if (pressed) {
            fillPaint.shader = RadialGradient(
                face.centerX(), face.centerY() - face.height() * 0.14f,
                maxOf(face.width(), face.height()) * 0.72f,
                intArrayOf(
                    blendColor(accent, Color.WHITE, 0.45f),
                    accent,
                    blendColor(accent, Color.BLACK, 0.36f)
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            fillPaint.shader = LinearGradient(
                face.centerX(), face.top, face.centerX(), face.bottom,
                intArrayOf(Color.parseColor("#181A20"), Color.parseColor("#030305"), Color.parseColor("#0D0F14")),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(face, cr, cr, fillPaint)
        fillPaint.shader = null

        // 4. Subtle inner backlit color aura radiating from center behind the glyph
        if (!pressed && hasColor) {
            fillPaint.shader = RadialGradient(
                face.centerX(), face.centerY(),
                minOf(face.width(), face.height()) * 0.62f,
                intArrayOf(Color.argb(46, ar, ag, ab), Color.argb(0, ar, ag, ab)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(face, cr, cr, fillPaint)
            fillPaint.shader = null
        }

        // 5. Crisp wet-glass top dome reflection (signature GameBanana Xbox shine!)
        val glossPad = (minOf(face.width(), face.height()) * 0.08f).coerceAtLeast(3f * dp)
        val glossRect = RectF(
            face.left + glossPad,
            face.top + 1.8f * dp,
            face.right - glossPad,
            face.top + face.height() * 0.47f
        )
        fillPaint.shader = LinearGradient(
            face.centerX(), glossRect.top, face.centerX(), glossRect.bottom,
            Color.argb(if (pressed) 165 else 128, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(glossRect, cr * 0.88f, cr * 0.88f, fillPaint)
        fillPaint.shader = null

        // 6. Sharp specular white curved highlight rim (top + bottom glass edge glint)
        val rimRect = RectF(face.left + 2.6f * dp, face.top + 2.6f * dp, face.right - 2.6f * dp, face.bottom - 2.6f * dp)
        val rimR = (cr - 2.6f * dp).coerceAtLeast(4f * dp)
        strokePaint.strokeWidth = (if (pressed) 1.5f else 1.25f) * dp
        strokePaint.shader = LinearGradient(
            face.centerX(), face.top, face.centerX(), face.bottom,
            intArrayOf(
                Color.argb(if (pressed) 235 else 210, 255, 255, 255),
                Color.argb(18, 255, 255, 255),
                Color.argb(if (pressed) 145 else 110, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rimRect, rimR, rimR, strokePaint)
        strokePaint.shader = null

        // 7. Outer crisp gunmetal / glowing accent bezel
        strokePaint.strokeWidth = (if (pressed) 1.9f else 1.3f) * dp
        strokePaint.color = when {
            pressed -> blendColor(accent, Color.WHITE, 0.48f)
            hasColor -> Color.argb(145, ar, ag, ab)
            else -> Color.parseColor("#525766")
        }
        canvas.drawRoundRect(face, cr, cr, strokePaint)
    }

    /**
     * Xbox Elite-style rounded capsule 3D bumper / menu pill button.
     */
    fun drawXboxPill3D(
        canvas: Canvas,
        rect: RectF,
        accent: Int,
        pressed: Boolean,
        dp: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        highlighted: Boolean = false
    ) {
        val pillR = rect.height() * 0.48f
        val sock = RectF(rect.left - 2.4f * dp, rect.top - 2.4f * dp, rect.right + 2.4f * dp, rect.bottom + 2.4f * dp)
        val sockR = sock.height() * 0.48f

        if (pressed) {
            strokePaint.strokeWidth = 8f * dp
            strokePaint.color = Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawRoundRect(rect, pillR, pillR, strokePaint)
        }

        // Recessed socket
        fillPaint.color = Color.parseColor("#060608")
        canvas.drawRoundRect(sock, sockR, sockR, fillPaint)
        strokePaint.strokeWidth = 1f * dp
        strokePaint.color = if (pressed) Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent))
                            else Color.parseColor("#26262E")
        canvas.drawRoundRect(sock, sockR, sockR, strokePaint)

        // 3D bottom lip when idle
        if (!pressed) {
            fillPaint.color = Color.parseColor("#09090C")
            val skirt = RectF(rect.left, rect.top + 3.4f * dp, rect.right, rect.bottom + 3.4f * dp)
            canvas.drawRoundRect(skirt, pillR, pillR, fillPaint)
        }

        val yShift = if (pressed) 1.8f * dp else -0.4f * dp
        val face = RectF(rect.left, rect.top + yShift, rect.right, rect.bottom + yShift)
        val faceR = face.height() * 0.48f

        // Glossy metallic obsidian cap
        val topCol = when {
            pressed -> blendColor(accent, Color.WHITE, 0.42f)
            highlighted -> Color.parseColor("#313138")
            else -> Color.parseColor("#2A2A31")
        }
        val midCol = when {
            pressed -> accent
            highlighted -> Color.parseColor("#18181D")
            else -> Color.parseColor("#141418")
        }
        val botCol = when {
            pressed -> blendColor(accent, Color.BLACK, 0.30f)
            else -> Color.parseColor("#09090C")
        }
        fillPaint.shader = LinearGradient(
            face.centerX(), face.top, face.centerX(), face.bottom,
            intArrayOf(topCol, midCol, botCol),
            floatArrayOf(0f, 0.54f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(face, faceR, faceR, fillPaint)
        fillPaint.shader = null

        // Curved top polycarbonate highlight
        fillPaint.shader = LinearGradient(
            face.centerX(), face.top + 1.5f * dp, face.centerX(), face.top + face.height() * 0.46f,
            Color.argb(if (pressed) 138 else 76, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        val glossPad = face.height() * 0.14f
        canvas.drawRoundRect(
            face.left + glossPad, face.top + 1.6f * dp, face.right - glossPad, face.top + face.height() * 0.46f,
            faceR * 0.72f, faceR * 0.72f, fillPaint
        )
        fillPaint.shader = null

        // Subtle colored bevel rim (Xbox style!)
        strokePaint.strokeWidth = (if (pressed) 1.6f else 1.15f) * dp
        strokePaint.color = when {
            pressed -> blendColor(accent, Color.WHITE, 0.45f)
            highlighted -> Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent))
            accent != Color.WHITE -> Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))
            else -> Color.parseColor("#3E3E47")
        }
        canvas.drawRoundRect(face, faceR, faceR, strokePaint)
    }

    fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.argb(
            255,
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
    }

    fun drawIcon(
        canvas: Canvas,
        icon: String,
        cx: Float,
        cy: Float,
        size: Float,
        tint: Int,
        paint: Paint
    ) {
        val s = size * 0.5f
        val path = Path()
        paint.style = Paint.Style.FILL
        paint.color = tint

        when (icon) {
            "gamepad" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.11f
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                val body = RectF(cx - s, cy - s * 0.56f, cx + s, cy + s * 0.56f)
                canvas.drawRoundRect(body, s * 0.45f, s * 0.45f, paint)
                // Mini dpad
                canvas.drawLine(cx - s * 0.62f, cy, cx - s * 0.28f, cy, paint)
                canvas.drawLine(cx - s * 0.45f, cy - s * 0.18f, cx - s * 0.45f, cy + s * 0.18f, paint)
                // Mini face dots
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx + s * 0.42f, cy - s * 0.14f, size * 0.08f, paint)
                canvas.drawCircle(cx + s * 0.58f, cy + s * 0.12f, size * 0.08f, paint)
            }

            "fight" -> {
                // Stylized 3D fist / gauntlet icon
                val r = RectF(cx - s * 0.72f, cy - s * 0.62f, cx + s * 0.72f, cy + s * 0.28f)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(r, s * 0.28f, s * 0.28f, paint)
                val wrist = RectF(cx - s * 0.45f, cy + s * 0.34f, cx + s * 0.45f, cy + s * 0.74f)
                canvas.drawRoundRect(wrist, s * 0.18f, s * 0.18f, paint)
                // Knuckle ridges (knockout shadow lines)
                paint.color = Color.argb(110, 0, 0, 0)
                paint.strokeWidth = size * 0.08f
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - s * 0.25f, cy - s * 0.55f, cx - s * 0.25f, cy + s * 0.02f, paint)
                canvas.drawLine(cx + s * 0.0f, cy - s * 0.55f, cx + s * 0.0f, cy + s * 0.02f, paint)
                canvas.drawLine(cx + s * 0.25f, cy - s * 0.55f, cx + s * 0.25f, cy + s * 0.02f, paint)
            }

            "racing" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.12f
                canvas.drawCircle(cx, cy, s * 0.84f, paint)
                canvas.drawLine(cx - s * 0.78f, cy, cx + s * 0.78f, cy, paint)
                canvas.drawLine(cx, cy, cx, cy + s * 0.78f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, s * 0.22f, paint)
            }

            "kbm" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.11f
                val frame = RectF(cx - s, cy - s * 0.62f, cx + s, cy + s * 0.62f)
                canvas.drawRoundRect(frame, s * 0.22f, s * 0.22f, paint)
                paint.style = Paint.Style.FILL
                for (i in -1..1) {
                    canvas.drawCircle(cx + i * s * 0.42f, cy - s * 0.18f, size * 0.075f, paint)
                }
                canvas.drawRoundRect(
                    RectF(cx - s * 0.45f, cy + s * 0.15f, cx + s * 0.45f, cy + s * 0.34f),
                    4f, 4f, paint
                )
            }

            "settings" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.12f
                canvas.drawCircle(cx, cy, s * 0.44f, paint)
                paint.style = Paint.Style.FILL
                for (i in 0 until 8) {
                    val ang = Math.toRadians(i * 45.0)
                    val tx = cx + (cos(ang) * s * 0.76f).toFloat()
                    val ty = cy + (sin(ang) * s * 0.76f).toFloat()
                    canvas.drawCircle(tx, ty, size * 0.105f, paint)
                }
            }

            "punch" -> {
                val r = RectF(cx - s * 0.76f, cy - s * 0.52f, cx + s * 0.76f, cy + s * 0.40f)
                canvas.drawRoundRect(r, s * 0.30f, s * 0.30f, paint)
                // Side thumb
                canvas.drawRoundRect(RectF(cx - s * 0.84f, cy - s * 0.05f, cx - s * 0.32f, cy + s * 0.56f), s * 0.2f, s * 0.2f, paint)
                paint.color = Color.argb(95, 0, 0, 0)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.08f
                canvas.drawLine(cx - s * 0.22f, cy - s * 0.48f, cx - s * 0.22f, cy - s * 0.02f, paint)
                canvas.drawLine(cx + s * 0.14f, cy - s * 0.48f, cx + s * 0.14f, cy - s * 0.02f, paint)
                canvas.drawLine(cx + s * 0.46f, cy - s * 0.48f, cx + s * 0.46f, cy - s * 0.02f, paint)
            }

            "kick" -> {
                // Dynamic angled boot / strike silhouette
                path.moveTo(cx - s * 0.72f, cy - s * 0.65f)
                path.lineTo(cx - s * 0.16f, cy - s * 0.65f)
                path.lineTo(cx - s * 0.04f, cy + s * 0.08f)
                path.lineTo(cx + s * 0.78f, cy + s * 0.22f)
                path.lineTo(cx + s * 0.72f, cy + s * 0.65f)
                path.lineTo(cx - s * 0.52f, cy + s * 0.52f)
                path.close()
                canvas.drawPath(path, paint)
            }

            "flame" -> {
                // Multi-tongue roaring fire icon with hollow inner core
                paint.style = Paint.Style.FILL
                path.moveTo(cx, cy - s * 0.96f)
                path.cubicTo(cx + s * 0.24f, cy - s * 0.56f, cx + s * 0.62f, cy - s * 0.42f, cx + s * 0.48f, cy - s * 0.04f)
                path.cubicTo(cx + s * 0.68f, cy - s * 0.14f, cx + s * 0.80f, cy + s * 0.28f, cx + s * 0.66f, cy + s * 0.58f)
                path.cubicTo(cx + s * 0.50f, cy + s * 0.90f, cx + s * 0.18f, cy + s * 0.98f, cx, cy + s * 0.96f)
                path.cubicTo(cx - s * 0.18f, cy + s * 0.98f, cx - s * 0.54f, cy + s * 0.88f, cx - s * 0.68f, cy + s * 0.52f)
                path.cubicTo(cx - s * 0.82f, cy + s * 0.14f, cx - s * 0.58f, cy - s * 0.30f, cx - s * 0.36f, cy - s * 0.46f)
                path.cubicTo(cx - s * 0.40f, cy - s * 0.20f, cx - s * 0.28f, cy - s * 0.06f, cx - s * 0.18f, cy - s * 0.10f)
                path.cubicTo(cx - s * 0.28f, cy - s * 0.48f, cx - s * 0.14f, cy - s * 0.78f, cx, cy - s * 0.96f)
                path.close()
                canvas.drawPath(path, paint)

                // Inner cutout flame tongue for crisp depth
                val inner = Path()
                inner.moveTo(cx + s * 0.02f, cy + s * 0.02f)
                inner.cubicTo(cx + s * 0.26f, cy + s * 0.26f, cx + s * 0.30f, cy + s * 0.62f, cx, cy + s * 0.76f)
                inner.cubicTo(cx - s * 0.28f, cy + s * 0.62f, cx - s * 0.24f, cy + s * 0.28f, cx + s * 0.02f, cy + s * 0.02f)
                inner.close()
                paint.color = Color.argb(145, 0, 0, 0)
                canvas.drawPath(inner, paint)
            }

            "bolt" -> {
                // Rage / Power lightning glyph
                path.moveTo(cx + s * 0.15f, cy - s * 0.92f)
                path.lineTo(cx - s * 0.62f, cy + s * 0.06f)
                path.lineTo(cx - s * 0.04f, cy + s * 0.06f)
                path.lineTo(cx - s * 0.22f, cy + s * 0.92f)
                path.lineTo(cx + s * 0.62f, cy - s * 0.08f)
                path.lineTo(cx + s * 0.05f, cy - s * 0.08f)
                path.close()
                canvas.drawPath(path, paint)
            }

            "grab" -> {
                // Interlocking dual grip / throw rings
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.13f
                canvas.drawCircle(cx - s * 0.32f, cy, s * 0.44f, paint)
                canvas.drawCircle(cx + s * 0.32f, cy, s * 0.44f, paint)
            }

            "pause" -> {
                canvas.drawRoundRect(RectF(cx - s * 0.55f, cy - s * 0.65f, cx - s * 0.16f, cy + s * 0.65f), 4f, 4f, paint)
                canvas.drawRoundRect(RectF(cx + s * 0.16f, cy - s * 0.65f, cx + s * 0.55f, cy + s * 0.65f), 4f, 4f, paint)
            }

            "reset" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.12f
                paint.strokeCap = Paint.Cap.ROUND
                val r = RectF(cx - s * 0.68f, cy - s * 0.68f, cx + s * 0.68f, cy + s * 0.68f)
                canvas.drawArc(r, -50f, 275f, false, paint)
                paint.style = Paint.Style.FILL
                path.moveTo(cx + s * 0.46f, cy - s * 0.90f)
                path.lineTo(cx + s * 0.86f, cy - s * 0.40f)
                path.lineTo(cx + s * 0.24f, cy - s * 0.36f)
                path.close()
                canvas.drawPath(path, paint)
            }

            "plane" -> {
                // Sleek top-down fighter jet silhouette
                paint.style = Paint.Style.FILL
                path.moveTo(cx, cy - s * 0.95f) // Nose
                path.lineTo(cx + s * 0.20f, cy - s * 0.25f)
                path.lineTo(cx + s * 0.94f, cy + s * 0.24f) // Right wing tip
                path.lineTo(cx + s * 0.86f, cy + s * 0.42f)
                path.lineTo(cx + s * 0.20f, cy + s * 0.26f)
                path.lineTo(cx + s * 0.16f, cy + s * 0.62f)
                path.lineTo(cx + s * 0.46f, cy + s * 0.82f) // Right tail
                path.lineTo(cx + s * 0.40f, cy + s * 0.96f)
                path.lineTo(cx, cy + s * 0.82f)
                path.lineTo(cx - s * 0.40f, cy + s * 0.96f)
                path.lineTo(cx - s * 0.46f, cy + s * 0.82f) // Left tail
                path.lineTo(cx - s * 0.16f, cy + s * 0.62f)
                path.lineTo(cx - s * 0.20f, cy + s * 0.26f)
                path.lineTo(cx - s * 0.86f, cy + s * 0.42f)
                path.lineTo(cx - s * 0.94f, cy + s * 0.24f) // Left wing tip
                path.lineTo(cx - s * 0.20f, cy - s * 0.25f)
                path.close()
                canvas.drawPath(path, paint)
            }

            "target" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.11f
                canvas.drawCircle(cx, cy, s * 0.72f, paint)
                canvas.drawLine(cx - s * 0.95f, cy, cx - s * 0.35f, cy, paint)
                canvas.drawLine(cx + s * 0.35f, cy, cx + s * 0.95f, cy, paint)
                canvas.drawLine(cx, cy - s * 0.95f, cx, cy - s * 0.35f, paint)
                canvas.drawLine(cx, cy + s * 0.35f, cx, cy + s * 0.95f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, s * 0.16f, paint)
            }

            "missile" -> {
                // Sleek fighter-jet rocket missile angled 45° with pointed nosecone, canards, swept fins & exhaust jet
                canvas.save()
                canvas.rotate(45f, cx, cy)
                paint.style = Paint.Style.FILL

                // Rocket exhaust plume streaking from nozzle
                val plume = Path().apply {
                    moveTo(cx - s * 0.14f, cy + s * 0.44f)
                    lineTo(cx, cy + s * 0.98f)
                    lineTo(cx + s * 0.14f, cy + s * 0.44f)
                    close()
                }
                paint.color = Color.argb(175, Color.red(tint), Color.green(tint), Color.blue(tint))
                canvas.drawPath(plume, paint)

                // Slim fuselage + sharp nosecone + forward canards + swept tail fins
                paint.color = tint
                path.moveTo(cx, cy - s * 1.00f)                // Razor nose tip
                path.lineTo(cx + s * 0.17f, cy - s * 0.56f)    // Right nose shoulder
                path.lineTo(cx + s * 0.36f, cy - s * 0.34f)    // Right forward canard tip
                path.lineTo(cx + s * 0.17f, cy - s * 0.24f)
                path.lineTo(cx + s * 0.17f, cy + s * 0.14f)
                path.lineTo(cx + s * 0.54f, cy + s * 0.46f)    // Right swept tail fin
                path.lineTo(cx + s * 0.44f, cy + s * 0.54f)
                path.lineTo(cx + s * 0.17f, cy + s * 0.40f)
                path.lineTo(cx + s * 0.14f, cy + s * 0.46f)    // Exhaust nozzle
                path.lineTo(cx - s * 0.14f, cy + s * 0.46f)
                path.lineTo(cx - s * 0.17f, cy + s * 0.40f)
                path.lineTo(cx - s * 0.44f, cy + s * 0.54f)    // Left swept tail fin
                path.lineTo(cx - s * 0.54f, cy + s * 0.46f)
                path.lineTo(cx - s * 0.17f, cy + s * 0.14f)
                path.lineTo(cx - s * 0.17f, cy - s * 0.24f)
                path.lineTo(cx - s * 0.36f, cy - s * 0.34f)    // Left forward canard tip
                path.lineTo(cx - s * 0.17f, cy - s * 0.56f)    // Left nose shoulder
                path.close()
                canvas.drawPath(path, paint)

                // Crisp warhead band stripe cutout
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.065f
                paint.color = Color.argb(140, 0, 0, 0)
                canvas.drawLine(cx - s * 0.14f, cy - s * 0.12f, cx + s * 0.14f, cy - s * 0.12f, paint)
                canvas.restore()
            }

            "gear" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.12f
                canvas.drawLine(cx, cy - s * 0.80f, cx, cy + s * 0.25f, paint)
                canvas.drawLine(cx - s * 0.42f, cy - s * 0.80f, cx + s * 0.42f, cy - s * 0.80f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy + s * 0.45f, s * 0.36f, paint)
                paint.color = Color.argb(140, 0, 0, 0)
                canvas.drawCircle(cx, cy + s * 0.45f, s * 0.16f, paint)
            }

            "eye" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.11f
                path.moveTo(cx - s * 0.92f, cy)
                path.quadTo(cx, cy - s * 0.82f, cx + s * 0.92f, cy)
                path.quadTo(cx, cy + s * 0.82f, cx - s * 0.92f, cy)
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, s * 0.28f, paint)
            }

            "flare" -> {
                // Bursting countermeasure flare starburst
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.105f
                paint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 8) {
                    val ang = Math.toRadians(i * 45.0)
                    val inner = if (i % 2 == 0) s * 0.28f else s * 0.36f
                    val outer = if (i % 2 == 0) s * 0.92f else s * 0.68f
                    canvas.drawLine(
                        cx + (cos(ang) * inner).toFloat(),
                        cy + (sin(ang) * inner).toFloat(),
                        cx + (cos(ang) * outer).toFloat(),
                        cy + (sin(ang) * outer).toFloat(),
                        paint
                    )
                }
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, s * 0.26f, paint)
            }

            "psp" -> {
                // Minimal portable handheld silhouette (PSP/PPSSPP)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.11f
                canvas.drawRoundRect(
                    cx - s * 0.96f, cy - s * 0.56f,
                    cx + s * 0.96f, cy + s * 0.56f,
                    s * 0.42f, s * 0.42f, paint
                )
                // Center screen
                canvas.drawRect(cx - s * 0.44f, cy - s * 0.30f, cx + s * 0.44f, cy + s * 0.30f, paint)
                // Left stick & right dots
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx - s * 0.68f, cy, s * 0.11f, paint)
                canvas.drawCircle(cx + s * 0.68f, cy - s * 0.16f, s * 0.065f, paint)
                canvas.drawCircle(cx + s * 0.68f, cy + s * 0.16f, s * 0.065f, paint)
            }
        }
    }

    fun makeSubTextPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#737373")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
