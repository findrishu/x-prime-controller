package com.pocketpad.controller

import org.json.JSONObject

object Protocol {
    const val DEFAULT_PORT = 55555
    const val DEFAULT_TCP_PORT = 55556
    const val MAX_PLAYERS = 4

    const val BTN_DPAD_UP = 0x0001
    const val BTN_DPAD_DOWN = 0x0002
    const val BTN_DPAD_LEFT = 0x0004
    const val BTN_DPAD_RIGHT = 0x0008
    const val BTN_START = 0x0010
    const val BTN_BACK = 0x0020
    const val BTN_LEFT_THUMB = 0x0040
    const val BTN_RIGHT_THUMB = 0x0080
    const val BTN_LEFT_SHOULDER = 0x0100
    const val BTN_RIGHT_SHOULDER = 0x0200
    const val BTN_GUIDE = 0x0400
    const val BTN_A = 0x1000
    const val BTN_B = 0x2000
    const val BTN_X = 0x4000
    const val BTN_Y = 0x8000

    data class GamepadState(
        var lx: Float = 0f,
        var ly: Float = 0f,
        var rx: Float = 0f,
        var ry: Float = 0f,
        var lt: Float = 0f,
        var rt: Float = 0f,
        var btns: Int = 0
    ) {
        fun isNeutral(): Boolean =
            lx == 0f && ly == 0f && rx == 0f && ry == 0f && lt == 0f && rt == 0f && btns == 0

        fun copy(): GamepadState = GamepadState(lx, ly, rx, ry, lt, rt, btns)
    }

    data class DiscoveredPc(
        val ip: String,
        val port: Int,
        val name: String,
        val xboxReady: Boolean,
        val rttMs: Int
    )

    fun buildGamepadPacket(
        seq: Int,
        s: GamepadState,
        clientId: String? = null,
        preferredSlot: Int = -1
    ): ByteArray {
        val json = JSONObject().apply {
            put("t", "gp")
            put("seq", seq)
            put("lx", round3(s.lx))
            put("ly", round3(s.ly))
            put("rx", round3(s.rx))
            put("ry", round3(s.ry))
            put("lt", round3(s.lt))
            put("rt", round3(s.rt))
            put("btns", s.btns)
            if (!clientId.isNullOrBlank()) put("cid", clientId)
            if (preferredSlot in 0 until MAX_PLAYERS) put("slot", preferredSlot)
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    private fun round3(v: Float): Double = kotlin.math.round(v * 1000.0) / 1000.0
}
