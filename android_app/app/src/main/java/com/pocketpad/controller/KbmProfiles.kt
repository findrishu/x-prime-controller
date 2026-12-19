package com.pocketpad.controller

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Game-wise customizable keybinding profiles for KBM mode.
 * Built-in presets: JET / SIM (default), WT AIR (War Thunder Aircraft), WT TANK (War Thunder Ground),
 * plus CUSTOM (fully editable per button and persisted in SharedPreferences).
 */
object KbmProfiles {

    private const val PREFS_NAME = "xprime_kbm_profiles"
    private const val KEY_ACTIVE = "active_profile"
    private const val KEY_OVERRIDES_PREFIX = "overrides_"

    data class KeyOverride(
        val label: String,
        val sub: String,
        val keys: List<String>,
        val kind: String = "key" // "key" | "mouse"
    )

    data class ProfileMeta(
        val id: String,
        val shortName: String,
        val title: String,
        val description: String
    )

    val PROFILES = listOf(
        ProfileMeta("jet", "JET/SIM", "Jet / Flight Sim", "Original Viper-style layout (T/G throttle, Space gun, F/U/Z/X)"),
        ProfileMeta("wt_air", "WT AIR", "War Thunder — Air", "Mouse-Aim jets/props (LMB cannon, RMB zoom, Space bomb, R rocket, F flaps, G gear, H airbrake, Shift WEP)"),
        ProfileMeta("wt_tank", "WT TANK", "War Thunder — Ground", "Tanks & SPAA (LMB cannon, Space MG, Shift sniper zoom, B binoc, G smoke, F repair, 5 arty, 6 exting)"),
        ProfileMeta("custom", "CUSTOM", "Custom Profile", "Start from any layout and remap any button to match your game")
    )

    private val PRESETS: Map<String, Map<String, KeyOverride>> = mapOf(
        "wt_air" to mapOf(
            "top_esc" to KeyOverride("PAUSE", "ESC", listOf("esc")),
            "r2_y" to KeyOverride("BAIL", "J•HOLD", listOf("j")),
            "top_i" to KeyOverride("SMOKE", "L", listOf("l")),
            "top_t" to KeyOverride("WEP", "SHIFT", listOf("shift")),
            "top_n" to KeyOverride("MAP", "M", listOf("m")),
            "top_tab" to KeyOverride("VIEW", "V", listOf("v")),
            "top_o" to KeyOverride("SCORE", "TAB", listOf("tab")),
            "top_r" to KeyOverride("RLOAD", "R", listOf("r")),
            "boost" to KeyOverride("WEP", "SHIFT", listOf("shift")),
            "top_g" to KeyOverride("AIRBK", "H", listOf("h")),
            "brake" to KeyOverride("BRAKE", "B", listOf("b")),
            "top_b" to KeyOverride("BRK", "B", listOf("b")),
            "top_l" to KeyOverride("GEAR", "G", listOf("g")),
            "top_q" to KeyOverride("RUD L", "Q", listOf("q")),
            "top_e" to KeyOverride("RUD R", "E", listOf("e")),
            "r2_u" to KeyOverride("ROCKET", "R", listOf("r")),
            "r2_k" to KeyOverride("FLAPS", "F", listOf("f")),
            "r2_j" to KeyOverride("LOOK", "C", listOf("c")),
            "msl" to KeyOverride("BOMB", "SPACE", listOf("space")),
            "flare" to KeyOverride("TGT", "X", listOf("x")),
            "zlock" to KeyOverride("ZOOM", "RMB", listOf("right"), kind = "mouse"),
            "fire" to KeyOverride("FIRE", "LMB", listOf("left"), kind = "mouse")
        ),
        "wt_tank" to mapOf(
            "top_esc" to KeyOverride("PAUSE", "ESC", listOf("esc")),
            "r2_y" to KeyOverride("LEAVE", "J•HOLD", listOf("j")),
            "top_i" to KeyOverride("AMMO 1", "1", listOf("1")),
            "top_t" to KeyOverride("AMMO 2", "2", listOf("2")),
            "top_n" to KeyOverride("MAP", "M", listOf("m")),
            "top_tab" to KeyOverride("LOOK", "C", listOf("c")),
            "top_o" to KeyOverride("SCORE", "TAB", listOf("tab")),
            "top_r" to KeyOverride("RLOAD", "R", listOf("r")),
            "boost" to KeyOverride("CRUISE", "E", listOf("e")),
            "top_g" to KeyOverride("REPAIR", "F", listOf("f")),
            "brake" to KeyOverride("BRAKE", "SPACE", listOf("space")),
            "top_b" to KeyOverride("TOW", "0", listOf("0")),
            "top_l" to KeyOverride("NVD", "N", listOf("n")),
            "top_q" to KeyOverride("CR−", "Q", listOf("q")),
            "top_e" to KeyOverride("CR+", "E", listOf("e")),
            "r2_u" to KeyOverride("BINOC", "B", listOf("b")),
            "r2_k" to KeyOverride("ARTY", "5", listOf("5")),
            "r2_j" to KeyOverride("EXTG", "6", listOf("6")),
            "msl" to KeyOverride("MG", "SPACE", listOf("space")),
            "flare" to KeyOverride("SMOKE", "G", listOf("g")),
            "zlock" to KeyOverride("ZOOM", "SHIFT", listOf("shift")),
            "fire" to KeyOverride("FIRE", "LMB", listOf("left"), kind = "mouse")
        ),
        "custom" to (mapOf(
            "fire" to KeyOverride("FIRE", "LMB", listOf("left"), kind = "mouse"),
            "zlock" to KeyOverride("ZOOM", "RMB", listOf("right"), kind = "mouse")
        ))
    )

    fun getActiveProfileId(context: Context): String {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val id = sp.getString(KEY_ACTIVE, "jet") ?: "jet"
        return if (PROFILES.any { it.id == id }) id else "jet"
    }

    fun setActiveProfileId(context: Context, id: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE, id)
            .apply()
    }

    fun getProfileMeta(id: String): ProfileMeta =
        PROFILES.firstOrNull { it.id == id } ?: PROFILES.first()

    fun getEffectiveOverride(context: Context, profileId: String, controlId: String): KeyOverride? {
        val customMap = loadUserOverrides(context, profileId)
        customMap[controlId]?.let { return it }
        return PRESETS[profileId]?.get(controlId)
    }

    fun saveUserOverride(context: Context, profileId: String, controlId: String, ov: KeyOverride) {
        val map = loadUserOverrides(context, profileId).toMutableMap()
        map[controlId] = ov
        persistUserOverrides(context, profileId, map)
    }

    fun resetProfileOverrides(context: Context, profileId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_OVERRIDES_PREFIX + profileId)
            .apply()
    }

    private fun loadUserOverrides(context: Context, profileId: String): Map<String, KeyOverride> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_OVERRIDES_PREFIX + profileId, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val out = HashMap<String, KeyOverride>()
            val it = obj.keys()
            while (it.hasNext()) {
                val id = it.next()
                val item = obj.getJSONObject(id)
                val arr = item.optJSONArray("keys") ?: JSONArray()
                val keys = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val k = arr.optString(i).trim().lowercase()
                    if (k.isNotEmpty()) keys.add(k)
                }
                out[id] = KeyOverride(
                    label = item.optString("label"),
                    sub = item.optString("sub"),
                    keys = keys,
                    kind = item.optString("kind", "key")
                )
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun persistUserOverrides(context: Context, profileId: String, map: Map<String, KeyOverride>) {
        val root = JSONObject()
        for ((id, ov) in map) {
            val arr = JSONArray()
            ov.keys.forEach { arr.put(it) }
            val item = JSONObject().apply {
                put("label", ov.label)
                put("sub", ov.sub)
                put("keys", arr)
                put("kind", ov.kind)
            }
            root.put(id, item)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_OVERRIDES_PREFIX + profileId, root.toString())
            .apply()
    }

    /** Parse user text like "lmb", "rmb", "space", "ctrl, space" into clean keys + kind. */
    fun parseBindingInput(raw: String): Pair<String, List<String>> {
        val parts = raw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "key" to emptyList()
        val first = parts[0]
        return when (first) {
            "lmb", "left", "mouse1", "m1" -> "mouse" to listOf("left")
            "rmb", "right", "mouse2", "m2" -> "mouse" to listOf("right")
            "mmb", "middle", "mouse3", "m3" -> "mouse" to listOf("middle")
            else -> {
                val normalized = parts.map {
                    when (it) {
                        "escape" -> "esc"
                        "control" -> "ctrl"
                        "return" -> "enter"
                        else -> it
                    }
                }
                "key" to normalized
            }
        }
    }
}
