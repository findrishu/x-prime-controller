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
        ProfileMeta("wt_air", "WT AIR", "War Thunder — Air", "Dedicated Air Cockpit: Pitch (PgDn/PgUp), Throttle (W/S+WEP), Roll (A/D), Yaw (Q/E), Alt+H Hover, Giant FIRE (LMB+1+2), Bomb/Rocket/Zoom & Gyro Camera"),
        ProfileMeta("wt_tank", "WT TANK", "War Thunder — Ground", "Tanks & SPAA (LMB cannon, Space MG, Shift sniper zoom, B binoc, G smoke, F repair, 5 arty, 6 exting)"),
        ProfileMeta("custom", "CUSTOM", "Custom Profile", "Start from any layout and remap any button to match your game")
    )

    private val PRESETS: Map<String, Map<String, KeyOverride>> = mapOf(
        "wt_air" to mapOf(
            "top_esc" to KeyOverride("PAUSE", "ESC", listOf("esc")),
            "r2_y" to KeyOverride("BAIL", "J•HOLD", listOf("j")),
            "wt_hover" to KeyOverride("HOVER", "ALT+H", listOf("alt", "h")),
            "wt_flaps" to KeyOverride("FLAPS", "F", listOf("f")),
            "wt_gear" to KeyOverride("GEAR", "G", listOf("g")),
            "wt_airbk" to KeyOverride("AIRBK", "H", listOf("h")),
            "wt_smoke" to KeyOverride("SMOKE", "L", listOf("l")),
            "wt_map" to KeyOverride("MAP", "M", listOf("m")),
            "wt_view" to KeyOverride("VIEW", "V", listOf("v")),
            "wt_score" to KeyOverride("SCORE", "TAB", listOf("tab")),
            "wt_rload" to KeyOverride("RLOAD", "R", listOf("r")),
            "boost" to KeyOverride("WEP", "W", listOf("w")),
            "pit_up" to KeyOverride("PIT ▲", "PGDN", listOf("pgdn")),
            "pit_dn" to KeyOverride("PIT ▼", "PGUP", listOf("pgup")),
            "top_q" to KeyOverride("YAW L", "Q", listOf("q")),
            "top_e" to KeyOverride("YAW R", "E", listOf("e")),
            "w" to KeyOverride("THR +", "W", listOf("w")),
            "s" to KeyOverride("THR −", "S", listOf("s")),
            "a" to KeyOverride("ROLL L", "A", listOf("a")),
            "d" to KeyOverride("ROLL R", "D", listOf("d")),
            "wt_bomb" to KeyOverride("BOMB", "SPACE", listOf("space")),
            "wt_rkt" to KeyOverride("ROCKET", "R", listOf("r")),
            "wt_zoom" to KeyOverride("ZOOM", "RMB", listOf("rmb"), kind = "mouse"),
            "wt_tgt" to KeyOverride("TGT", "X", listOf("x")),
            "wt_look" to KeyOverride("LOOK", "C", listOf("c")),
            "fire" to KeyOverride("FIRE", "LMB•1•2", listOf("lmb", "1", "2"), kind = "combo")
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

    fun isGyroDefaultFor(profileId: String): Boolean =
        profileId == "wt_air" || profileId == "wt_tank"

    fun isMouseToken(token: String): Boolean =
        token in setOf("lmb", "rmb", "mmb", "left", "right", "middle", "mouse1", "mouse2", "mouse3", "m1", "m2", "m3")

    fun normalizeMouseToken(token: String): String = when (token.lowercase()) {
        "lmb", "left", "mouse1", "m1" -> "left"
        "rmb", "right", "mouse2", "m2" -> "right"
        "mmb", "middle", "mouse3", "m3" -> "middle"
        else -> token.lowercase()
    }

    /** Parse user text like "lmb", "rmb", "lmb, 1", "alt, h", "pgdn" into clean kind + tokens. */
    fun parseBindingInput(raw: String): Pair<String, List<String>> {
        val parts = raw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "key" to emptyList()
        val normalized = parts.map {
            when (it) {
                "escape" -> "esc"
                "control" -> "ctrl"
                "return" -> "enter"
                "pageup", "page up" -> "pgup"
                "pagedown", "page down" -> "pgdn"
                "mouse1", "m1" -> "lmb"
                "mouse2", "m2" -> "rmb"
                "mouse3", "m3" -> "mmb"
                else -> it
            }
        }
        val hasMouse = normalized.any { isMouseToken(it) }
        val hasKey = normalized.any { !isMouseToken(it) }
        val kind = when {
            hasMouse && hasKey -> "combo"
            hasMouse -> "mouse"
            else -> "key"
        }
        return kind to normalized
    }
}
