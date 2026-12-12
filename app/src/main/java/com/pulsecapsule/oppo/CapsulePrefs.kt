package com.pulsecapsule.oppo

import android.content.Context
import android.content.SharedPreferences

object CapsulePrefs {
    private const val PREF_NAME = "pulse_capsule_prefs"

    const val KEY_RUNNING = "is_running"
    const val KEY_SHOW_NOTIFS = "show_notifs"
    const val KEY_CANCEL_SYS_NOTIF = "cancel_sys_notif"
    const val KEY_PREVIEW_TOUCH = "preview_touch_zone"
    const val KEY_GLASS_STYLE = "glass_style"
    const val KEY_VOLUME_CAPSULE = "volume_capsule"
    const val KEY_NET_SPEED = "net_speed"
    const val KEY_LAN_SYNC = "lan_sync_enabled"
    const val KEY_AUTO_HIDE_SEC = "auto_hide_sec"
    const val KEY_ANIM_SPEED = "anim_speed"
    const val KEY_GLOW_LEVEL = "glow_level"
    const val KEY_DOT_LONG_ACTION = "dot_long_action"
    const val KEY_CHARGE_TARGET = "charge_target_pct"
    const val KEY_VIP_KEYWORDS = "vip_keywords"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"
    const val KEY_CAP_WIDTH = "cap_width_dp"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isShowNotifs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_NOTIFS, true)
    fun setShowNotifs(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_NOTIFS, v).apply()

    fun isCancelSysNotif(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CANCEL_SYS_NOTIF, false)
    fun setCancelSysNotif(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_CANCEL_SYS_NOTIF, v).apply()

    fun isPreviewTouch(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PREVIEW_TOUCH, false)
    fun setPreviewTouch(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_PREVIEW_TOUCH, v).apply()

    fun isGlassStyle(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GLASS_STYLE, true)
    fun setGlassStyle(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_GLASS_STYLE, v).apply()

    fun isVolumeCapsule(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_VOLUME_CAPSULE, true)
    fun setVolumeCapsule(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_VOLUME_CAPSULE, v).apply()

    fun isNetSpeed(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NET_SPEED, true)
    fun setNetSpeed(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_NET_SPEED, v).apply()

    fun isLanSyncEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LAN_SYNC, true)
    fun setLanSyncEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_LAN_SYNC, v).apply()

    fun getAutoHideSec(ctx: Context): Int = prefs(ctx).getInt(KEY_AUTO_HIDE_SEC, 5)
    fun setAutoHideSec(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_AUTO_HIDE_SEC, v).apply()

    fun getAnimSpeed(ctx: Context): Int = prefs(ctx).getInt(KEY_ANIM_SPEED, 1)
    fun setAnimSpeed(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_ANIM_SPEED, v).apply()

    fun getGlowLevel(ctx: Context): Int = prefs(ctx).getInt(KEY_GLOW_LEVEL, 2)
    fun setGlowLevel(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_GLOW_LEVEL, v).apply()

    fun getDotLongAction(ctx: Context): Int = prefs(ctx).getInt(KEY_DOT_LONG_ACTION, 0)
    fun setDotLongAction(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_DOT_LONG_ACTION, v).apply()

    fun getChargeTargetPct(ctx: Context): Int = prefs(ctx).getInt(KEY_CHARGE_TARGET, 90)
    fun setChargeTargetPct(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CHARGE_TARGET, v).apply()

    fun getVipKeywords(ctx: Context): String = prefs(ctx).getString(KEY_VIP_KEYWORDS, "") ?: ""
    fun setVipKeywords(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_VIP_KEYWORDS, v).apply()

    fun getPosX(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_X, 16)
    fun setPosX(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_X, v).apply()

    fun getPosY(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_Y, 6)
    fun setPosY(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_Y, v).apply()

    fun getCapWidthDp(ctx: Context): Int = prefs(ctx).getInt(KEY_CAP_WIDTH, 185)
    fun setCapWidthDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_WIDTH, v).apply()
}
