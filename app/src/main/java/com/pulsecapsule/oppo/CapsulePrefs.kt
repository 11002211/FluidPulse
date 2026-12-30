package com.pulsecapsule.oppo

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object CapsulePrefs {
    private const val PREF_NAME = "pulse_capsule_prefs"

    const val KEY_RUNNING = "is_running"
    const val KEY_SHOW_NOTIFS = "show_notifs"
    const val KEY_CANCEL_SYS_NOTIF = "cancel_sys_notif"
    const val KEY_PREVIEW_TOUCH = "preview_touch_zone"
    const val KEY_GLASS_STYLE = "glass_style"
    const val KEY_FROST = "glass_frost"
    const val KEY_LIQUID_GLASS = "liquid_glass"
    const val KEY_EXP_ANIM = "experimental_anim"
    const val KEY_VOLUME_CAPSULE = "volume_capsule"
    const val KEY_NET_SPEED = "net_speed"
    const val KEY_LAN_SYNC = "lan_sync_enabled"
    const val KEY_AUTO_HIDE_SEC = "auto_hide_sec"
    const val KEY_ANIM_SPEED = "anim_speed"
    const val KEY_MOTION_MODE = "island_motion_mode"
    const val KEY_GLOW_LEVEL = "glow_level"
    const val KEY_DOT_LONG_ACTION = "dot_long_action"
    const val KEY_CHARGE_TARGET = "charge_target_pct"
    const val KEY_VIP_KEYWORDS = "vip_keywords"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"
    const val KEY_POS_X_LAND = "pos_x_land"
    const val KEY_POS_Y_LAND = "pos_y_land"
    const val KEY_CAP_WIDTH = "cap_width_dp"
    const val KEY_CAP_OPACITY = "cap_opacity"
    const val KEY_CAP_CORNER = "cap_corner_dp"
    const val KEY_CAP_BORDER_W = "cap_border_w"
    const val KEY_CAP_TEXT_SCALE = "cap_text_scale"
    const val KEY_THEME_ID = "theme_id"
    const val KEY_MENU_LAYOUT_MODE = "menu_layout_mode"
    const val KEY_MINI_ISLAND_THEME = "mini_island_theme"
    const val KEY_EXP_ISLAND_THEME = "exp_island_theme"
    const val KEY_ICON_STYLE = "icon_style"
    const val KEY_HAPTIC = "haptic_enabled"
    const val KEY_FOCUS_MODE = "focus_mode"
    const val KEY_CINEMA_HIDE = "cinema_hide"
    const val KEY_PASS_THROUGH = "status_pass_through"
    const val KEY_IDLE_MODE = "idle_mode"
    const val KEY_EQ_STYLE = "eq_style"
    const val KEY_NIGHT_AMOLED = "night_amoled"
    const val KEY_TRACK_BEHAVIOR = "track_behavior"
    const val KEY_DOUBLE_TAP = "double_tap_action"
    const val KEY_TOOL_1 = "tool_slot_1"
    const val KEY_TOOL_2 = "tool_slot_2"
    const val KEY_TOOL_3 = "tool_slot_3"
    const val KEY_SMART_OTP = "smart_otp_enabled"
    const val KEY_PRIVACY_MASK = "privacy_mask"
    const val KEY_BT_AUTO_VOL = "bt_auto_vol"
    const val KEY_BT_VOL_PCT = "bt_vol_pct"
    const val KEY_BOOT_AUTO = "boot_auto_start"
    const val KEY_WHITELIST_PKGS = "whitelist_pkgs"
    const val KEY_MUTED_MAP = "muted_pkgs_json"
    const val KEY_DEVICE_UUID = "device_uuid"
    const val KEY_FIRST_WIZARD_DONE = "first_wizard_done"
    const val KEY_PROFILE_IS_TABLET = "profile_is_tablet"
    const val KEY_TIMELINE_JSON = "timeline_json"
    const val KEY_DRAG_MODE = "drag_position_mode"
    const val KEY_MANUAL_PEER_IP = "manual_peer_ip"
    const val KEY_LAST_VERIFIED_PEER_IP = "last_verified_peer_ip"
    const val KEY_LAN_PAIR_KEY = "lan_pair_key"
    const val KEY_LAN_ALLOW_REMOTE = "lan_allow_remote"
    const val KEY_LAN_ALLOW_FILES = "lan_allow_files"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun safeBool(ctx: Context, key: String, def: Boolean): Boolean {
        return try {
            prefs(ctx).getBoolean(key, def)
        } catch (_: ClassCastException) {
            prefs(ctx).edit().remove(key).apply()
            def
        }
    }

    private fun safeInt(ctx: Context, key: String, def: Int): Int {
        return try {
            prefs(ctx).getInt(key, def)
        } catch (_: ClassCastException) {
            prefs(ctx).edit().remove(key).apply()
            def
        }
    }

    private fun safeStr(ctx: Context, key: String, def: String): String {
        return try {
            prefs(ctx).getString(key, def) ?: def
        } catch (_: ClassCastException) {
            prefs(ctx).edit().remove(key).apply()
            def
        }
    }

    fun getDeviceUuid(ctx: Context): String {
        val p = prefs(ctx)
        var id = p.getString(KEY_DEVICE_UUID, null)
        if (id.isNullOrEmpty()) {
            id = UUID.randomUUID().toString().take(12)
            p.edit().putString(KEY_DEVICE_UUID, id).apply()
        }
        return id
    }

    fun isShowNotifs(ctx: Context) = safeBool(ctx, KEY_SHOW_NOTIFS, true)
    fun setShowNotifs(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_NOTIFS, v).apply()

    fun isCancelSysNotif(ctx: Context) = safeBool(ctx, KEY_CANCEL_SYS_NOTIF, false)
    fun setCancelSysNotif(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_CANCEL_SYS_NOTIF, v).apply()

    fun isPreviewTouch(ctx: Context) = safeBool(ctx, KEY_PREVIEW_TOUCH, false)
    fun setPreviewTouch(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_PREVIEW_TOUCH, v).apply()

    fun isGlassStyle(ctx: Context) = safeBool(ctx, KEY_GLASS_STYLE, true)
    fun setGlassStyle(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_GLASS_STYLE, v).apply()

    fun frost(ctx: Context) = safeInt(ctx, KEY_FROST, 52).coerceIn(0, 100)
    fun setFrost(ctx: Context, value: Int) = prefs(ctx).edit().putInt(KEY_FROST, value.coerceIn(0,100)).apply()
    fun isLiquidGlass(ctx: Context) = safeBool(ctx, KEY_LIQUID_GLASS, true)

    fun isEcoMode(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (pm?.isPowerSaveMode == true) return true
        return !isLiquidGlass(ctx) && !isExperimentalAnim(ctx) && getGlowLevel(ctx) == 0
    }
    fun setLiquidGlass(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LIQUID_GLASS, v).apply()

    fun isExperimentalAnim(ctx: Context): Boolean {
        return safeBool(ctx, KEY_EXP_ANIM, true)
    }
    fun setExperimentalAnim(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_EXP_ANIM, v).apply()

    fun isVolumeCapsule(ctx: Context) = safeBool(ctx, KEY_VOLUME_CAPSULE, true)
    fun setVolumeCapsule(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_VOLUME_CAPSULE, v).apply()

    fun isNetSpeed(ctx: Context) = safeBool(ctx, KEY_NET_SPEED, true)
    fun setNetSpeed(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_NET_SPEED, v).apply()

    fun isLanSyncEnabled(ctx: Context) = safeBool(ctx, KEY_LAN_SYNC, false)
    fun setLanSyncEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LAN_SYNC, v).apply()

    fun getAutoHideSec(ctx: Context) = safeInt(ctx, KEY_AUTO_HIDE_SEC, 5).coerceIn(3,20)
    fun setAutoHideSec(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_AUTO_HIDE_SEC, v).apply()

    fun getAnimSpeed(ctx: Context) = safeInt(ctx, KEY_ANIM_SPEED, 1)
    fun setAnimSpeed(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_ANIM_SPEED, v).apply()

    fun getMotionMode(ctx: Context) = safeInt(ctx, KEY_MOTION_MODE, 0).coerceIn(0, 3)
    fun setMotionMode(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_MOTION_MODE, v.coerceIn(0, 3)).apply()

    fun getGlowLevel(ctx: Context) = safeInt(ctx, KEY_GLOW_LEVEL, 2)
    fun setGlowLevel(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_GLOW_LEVEL, v).apply()

    fun getDotLongAction(ctx: Context) = safeInt(ctx, KEY_DOT_LONG_ACTION, 0)
    fun setDotLongAction(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_DOT_LONG_ACTION, v).apply()

    fun getChargeTargetPct(ctx: Context) = safeInt(ctx, KEY_CHARGE_TARGET, 85).coerceIn(50,100)
    fun setChargeTargetPct(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CHARGE_TARGET, v).apply()

    fun getVipKeywords(ctx: Context) = safeStr(ctx, KEY_VIP_KEYWORDS, "")
    fun setVipKeywords(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_VIP_KEYWORDS, v).apply()

    fun getPosX(ctx: Context, landscape: Boolean = false): Int {
        val k = if (landscape) KEY_POS_X_LAND else KEY_POS_X
        val def = (ctx.resources.displayMetrics.widthPixels - getCapWidthDp(ctx) * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(0) / 2
        return safeInt(ctx, k, def)
    }
    fun setPosX(ctx: Context, v: Int, landscape: Boolean = false) {
        val k = if (landscape) KEY_POS_X_LAND else KEY_POS_X
        prefs(ctx).edit().putInt(k, v.coerceAtLeast(0)).apply()
    }

    fun getPosY(ctx: Context, landscape: Boolean = false): Int {
        val k = if (landscape) KEY_POS_Y_LAND else KEY_POS_Y
        return safeInt(ctx, k, 8)
    }
    fun setPosY(ctx: Context, v: Int, landscape: Boolean = false) {
        val k = if (landscape) KEY_POS_Y_LAND else KEY_POS_Y
        prefs(ctx).edit().putInt(k, v.coerceAtLeast(0)).apply()
    }

    fun getCapWidthDp(ctx: Context): Int {
        val def = if (ctx.resources.configuration.smallestScreenWidthDp >= 600) 272 else 224
        return safeInt(ctx, KEY_CAP_WIDTH, def).coerceIn(140,360)
    }
    fun setCapWidthDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_WIDTH, v).apply()

    fun getCapOpacity(ctx: Context) = safeInt(ctx, KEY_CAP_OPACITY, 45).coerceIn(15, 95)
    fun setCapOpacity(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_OPACITY, v).apply()

    fun getCapCornerDp(ctx: Context) = safeInt(ctx, KEY_CAP_CORNER, 24).coerceIn(12, 34)
    fun setCapCornerDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_CORNER, v).apply()

    fun getCapBorderWidthDp(ctx: Context) = safeInt(ctx, KEY_CAP_BORDER_W, 1).coerceIn(1, 3)
    fun setCapBorderWidthDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_BORDER_W, v).apply()

    fun getCapTextScale(ctx: Context) = safeInt(ctx, KEY_CAP_TEXT_SCALE, 100).coerceIn(85, 120)
    fun setCapTextScale(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_TEXT_SCALE, v).apply()

    fun getThemeId(ctx: Context) = safeInt(ctx, KEY_THEME_ID, 0).coerceIn(0, 8)
    fun setThemeId(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_THEME_ID, v.coerceIn(0, 8)).apply()

    fun getMenuLayoutMode(ctx: Context) = safeInt(ctx, KEY_MENU_LAYOUT_MODE, 0).coerceIn(0, 4)
    fun setMenuLayoutMode(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_MENU_LAYOUT_MODE, v.coerceIn(0, 4)).apply()

    fun getMiniIslandTheme(ctx: Context) = safeInt(ctx, KEY_MINI_ISLAND_THEME, 12).coerceIn(0, 13)
    fun setMiniIslandTheme(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_MINI_ISLAND_THEME, v.coerceIn(0, 13)).apply()

    fun getExpIslandTheme(ctx: Context) = safeInt(ctx, KEY_EXP_ISLAND_THEME, 13).coerceIn(0, 13)
    fun setExpIslandTheme(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_EXP_ISLAND_THEME, v.coerceIn(0, 13)).apply()

    fun getIconStyle(ctx: Context) = safeInt(ctx, KEY_ICON_STYLE, 0)
    fun setIconStyle(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_ICON_STYLE, v).apply()

    fun isHapticEnabled(ctx: Context) = safeBool(ctx, KEY_HAPTIC, true)
    fun setHapticEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_HAPTIC, v).apply()

    fun isFocusMode(ctx: Context) = safeBool(ctx, KEY_FOCUS_MODE, false)
    fun setFocusMode(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_FOCUS_MODE, v).apply()

    fun isCinemaHide(ctx: Context) = safeBool(ctx, KEY_CINEMA_HIDE, true)
    fun setCinemaHide(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_CINEMA_HIDE, v).apply()

    fun isStatusPassThrough(ctx: Context) = safeBool(ctx, KEY_PASS_THROUGH, false)
    fun setStatusPassThrough(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_PASS_THROUGH, v).apply()

    fun getIdleMode(ctx: Context) = safeInt(ctx, KEY_IDLE_MODE, 0)
    fun setIdleMode(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_IDLE_MODE, v).apply()

    fun getEqStyle(ctx: Context) = safeInt(ctx, KEY_EQ_STYLE, 0)
    fun setEqStyle(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_EQ_STYLE, v).apply()

    fun isNightAmoled(ctx: Context) = safeBool(ctx, KEY_NIGHT_AMOLED, false)
    fun setNightAmoled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_NIGHT_AMOLED, v).apply()

    fun getTrackBehavior(ctx: Context) = safeInt(ctx, KEY_TRACK_BEHAVIOR, 0)
    fun setTrackBehavior(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_TRACK_BEHAVIOR, v).apply()

    fun getDoubleTapAction(ctx: Context) = safeInt(ctx, KEY_DOUBLE_TAP, 0)
    fun setDoubleTapAction(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_DOUBLE_TAP, v).apply()

    // Tool slots: 0=Fener, 1=Sessiz, 2=Pomodoro, 3=Pano Gönder, 4=Eşitle, 5=Çaldır, 6=Odak
    fun getToolSlot(ctx: Context, slot: Int): Int {
        val isTab = ctx.resources.configuration.smallestScreenWidthDp >= 600
        return when (slot) {
            1 -> safeInt(ctx, KEY_TOOL_1, if (isTab) 6 else 0)
            2 -> safeInt(ctx, KEY_TOOL_2, if (isTab) 3 else 1)
            else -> safeInt(ctx, KEY_TOOL_3, 2)
        }
    }
    fun setToolSlot(ctx: Context, slot: Int, valId: Int) {
        val k = when (slot) {
            1 -> KEY_TOOL_1
            2 -> KEY_TOOL_2
            else -> KEY_TOOL_3
        }
        prefs(ctx).edit().putInt(k, valId).apply()
    }

    fun isSmartOtpEnabled(ctx: Context) = safeBool(ctx, KEY_SMART_OTP, false)
    fun setSmartOtpEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SMART_OTP, v).apply()

    fun isPrivacyMask(ctx: Context) = safeBool(ctx, KEY_PRIVACY_MASK, false)
    fun setPrivacyMask(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_PRIVACY_MASK, v).apply()

    fun isBtAutoVol(ctx: Context) = safeBool(ctx, KEY_BT_AUTO_VOL, false)
    fun setBtAutoVol(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_BT_AUTO_VOL, v).apply()

    fun getBtVolPct(ctx: Context) = safeInt(ctx, KEY_BT_VOL_PCT, 45).coerceIn(0,100)
    fun setBtVolPct(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_BT_VOL_PCT, v).apply()

    fun isBootAutoStart(ctx: Context) = safeBool(ctx, KEY_BOOT_AUTO, false)
    fun setBootAutoStart(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_BOOT_AUTO, v).apply()

    fun isDragMode(ctx: Context) = safeBool(ctx, KEY_DRAG_MODE, false)
    fun getManualPeerIp(ctx: Context) = safeStr(ctx, KEY_MANUAL_PEER_IP, "").trim()
    fun setManualPeerIp(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_MANUAL_PEER_IP, v.trim()).apply()
    fun getLastVerifiedPeerIp(ctx: Context): String = safeStr(ctx, KEY_LAST_VERIFIED_PEER_IP, "").trim()
    fun setLastVerifiedPeerIp(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_LAST_VERIFIED_PEER_IP, v.trim()).apply()
    fun setDragMode(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_DRAG_MODE, v).apply()

    fun getWhitelistPkgs(ctx: Context) = safeStr(ctx, KEY_WHITELIST_PKGS, "")
    fun setWhitelistPkgs(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_WHITELIST_PKGS, v).apply()

    fun mutePackage30Min(ctx: Context, pkg: String) {
        try {
            val obj = JSONObject(safeStr(ctx, KEY_MUTED_MAP, "{}"))
            obj.put(pkg, System.currentTimeMillis() + 30 * 60_000L)
            prefs(ctx).edit().putString(KEY_MUTED_MAP, obj.toString()).apply()
        } catch (_: Exception) {}
    }

    fun isPackageMuted(ctx: Context, pkg: String): Boolean {
        return try {
            val obj = JSONObject(safeStr(ctx, KEY_MUTED_MAP, "{}"))
            val until = obj.optLong(pkg, 0L)
            until > System.currentTimeMillis()
        } catch (_: Exception) {
            false
        }
    }

    fun appendTimeline(ctx: Context, tag: String, detail: String) {
        try {
            val arr = JSONArray(safeStr(ctx, KEY_TIMELINE_JSON, "[]"))
            val next = JSONArray()
            next.put(JSONObject().apply {
                put("ts", System.currentTimeMillis())
                put("tag", tag)
                put("detail", detail)
            })
            val limit = minOf(arr.length(), 9)
            for (i in 0 until limit) next.put(arr.get(i))
            prefs(ctx).edit().putString(KEY_TIMELINE_JSON, next.toString()).apply()
        } catch (_: Exception) {}
    }

    fun getTimeline(ctx: Context): List<Triple<Long, String, String>> {
        val out = mutableListOf<Triple<Long, String, String>>()
        try {
            val arr = JSONArray(safeStr(ctx, KEY_TIMELINE_JSON, "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Triple(o.optLong("ts", 0L), o.optString("tag", ""), o.optString("detail", "")))
            }
        } catch (_: Exception) {}
        return out
    }

    fun clearTimeline(ctx: Context) {
        prefs(ctx).edit().remove(KEY_TIMELINE_JSON).apply()
    }

    fun exportAllToJson(ctx: Context): String {
        val obj = JSONObject()
        for ((k, v) in prefs(ctx).all) {
            if (k == KEY_LAN_PAIR_KEY || k == KEY_TIMELINE_JSON || k == KEY_MUTED_MAP || k == KEY_DEVICE_UUID || k == KEY_RUNNING) continue
            obj.put(k, v)
        }
        return obj.toString(2)
    }

    fun importAllFromJson(ctx: Context, jsonStr: String): Boolean {
        return try {
            val obj = JSONObject(jsonStr)
            val ed = prefs(ctx).edit()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k in setOf(KEY_DEVICE_UUID, KEY_LAN_PAIR_KEY, KEY_LAN_ALLOW_REMOTE, KEY_LAN_ALLOW_FILES, KEY_LAN_SYNC, KEY_RUNNING)) continue
                when (val v = obj.get(k)) {
                    is Boolean -> ed.putBoolean(k, v)
                    is Int -> ed.putInt(k, v)
                    is String -> ed.putString(k, v)
                }
            }
            ed.apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getLanPairKey(ctx: Context): String {
        val cur = safeStr(ctx, KEY_LAN_PAIR_KEY, "").trim()
        if (cur.length >= 16) return cur
        val bytes = ByteArray(32)
        java.security.SecureRandom().nextBytes(bytes)
        val gen = android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        prefs(ctx).edit().putString(KEY_LAN_PAIR_KEY, gen).apply()
        return gen
    }
    fun setLanPairKey(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_LAN_PAIR_KEY, v.trim()).apply()

    fun isLanAllowRemote(ctx: Context) = safeBool(ctx, KEY_LAN_ALLOW_REMOTE, false)
    fun setLanAllowRemote(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LAN_ALLOW_REMOTE, v).apply()

    fun isLanAllowFiles(ctx: Context) = safeBool(ctx, KEY_LAN_ALLOW_FILES, false)
    fun setLanAllowFiles(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LAN_ALLOW_FILES, v).apply()

}
