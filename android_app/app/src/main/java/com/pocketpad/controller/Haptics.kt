package com.pocketpad.controller

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Hardware motor haptics helper using MEDIA/GAME vibration usage so tactile feedback
 * works crisply even when the phone has system "Touch feedback" turned OFF or is on silent.
 */
object Haptics {

    private fun getVibrator(context: Context): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun vibrateEffect(context: Context, effect: VibrationEffect) {
        val vib = getVibrator(context) ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Uses MEDIA channel (typically MEDIUM even when TOUCH = OFF)
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_MEDIA)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, attrs)
            }
        } catch (_: Exception) {
            try {
                vib.vibrate(effect)
            } catch (_: Exception) {
            }
        }
    }

    /** Crisp mechanical tap (buttons, keys, D-pad, tabs). */
    fun click(context: Context, enabled: Boolean) {
        if (!enabled) return
        vibrateEffect(context, VibrationEffect.createOneShot(18L, 195))
    }

    /** Strong punchy kick (FIRE, MISSILE, NITRO, RAGE, HEAT, combos). */
    fun heavy(context: Context, enabled: Boolean) {
        if (!enabled) return
        vibrateEffect(context, VibrationEffect.createOneShot(28L, 255))
    }

    /** Subtle detent tick (throttle/pedal notch every 10%). */
    fun detent(context: Context, enabled: Boolean) {
        if (!enabled) return
        vibrateEffect(context, VibrationEffect.createOneShot(10L, 135))
    }

    /** Crisp double pulse (ZERO calibration / connect). */
    fun doublePulse(context: Context, enabled: Boolean) {
        if (!enabled) return
        val timings = longArrayOf(0L, 16L, 42L, 22L)
        val amps = intArrayOf(0, 180, 0, 240)
        vibrateEffect(context, VibrationEffect.createWaveform(timings, amps, -1))
    }

    /** Escalating core-ready power-up waveform synced with startup sound on app open. */
    fun startupPowerUp(context: Context, enabled: Boolean) {
        if (!enabled) return
        val timings = longArrayOf(0L, 28L, 65L, 40L, 55L, 52L, 55L, 88L)
        val amps = intArrayOf(0, 145, 0, 190, 0, 230, 0, 255)
        vibrateEffect(context, VibrationEffect.createWaveform(timings, amps, -1))
    }

    private var fireLoopActive = false

    /**
     * Continuous real-controller gun/cannon recoil loop while FIRE is held.
     * Repeats on the hardware vibrator motor (~15 rounds/sec) until stopLoop() is called.
     */
    fun startFireLoop(context: Context, enabled: Boolean) {
        if (!enabled || fireLoopActive) return
        val vib = getVibrator(context) ?: return
        if (!vib.hasVibrator()) return
        fireLoopActive = true
        val timings = longArrayOf(0L, 22L, 46L)
        val amps = intArrayOf(0, 245, 0)
        val effect = VibrationEffect.createWaveform(timings, amps, 0)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_MEDIA)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, attrs)
            }
        } catch (_: Exception) {
            try {
                vib.vibrate(effect)
            } catch (_: Exception) {
            }
        }
    }

    /** Stops any active continuous recoil haptic loop immediately. */
    fun stopLoop(context: Context) {
        if (!fireLoopActive) return
        fireLoopActive = false
        try {
            getVibrator(context)?.cancel()
        } catch (_: Exception) {
        }
    }

    /** Game rumble feedback sent from PC XInput. */
    fun rumble(context: Context, enabled: Boolean, intensity: Float) {
        if (!enabled || intensity < 0.05f || fireLoopActive) return
        val amp = (intensity.coerceIn(0f, 1f) * 255f).toInt().coerceIn(20, 255)
        vibrateEffect(context, VibrationEffect.createOneShot(50L, amp))
    }
}
