package com.pulsecapsule.oppo

import android.content.Context
import android.content.SharedPreferences

object CapsulePrefs {
    private const val PREF_NAME = "pulse_capsule_prefs"

    const val KEY_RUNNING = "is_running"
    const val KEY_SHOW_NOTIFS = "show_notifs"
    const val KEY_CANCEL_SYS_NOTIF = "cancel_sys_notif"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"
    const val KEY_CAP_WIDTH = "cap_width_dp"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isShowNotifs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_NOTIFS, true)
    fun setShowNotifs(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_NOTIFS, v).apply()

    fun isCancelSysNotif(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CANCEL_SYS_NOTIF, false)
    fun setCancelSysNotif(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_CANCEL_SYS_NOTIF, v).apply()

    fun getPosX(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_X, 16)
    fun setPosX(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_X, v).apply()

    fun getPosY(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_Y, 8)
    fun setPosY(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_Y, v).apply()

    fun getCapWidthDp(ctx: Context): Int = prefs(ctx).getInt(KEY_CAP_WIDTH, 175)
    fun setCapWidthDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_WIDTH, v).apply()
}
