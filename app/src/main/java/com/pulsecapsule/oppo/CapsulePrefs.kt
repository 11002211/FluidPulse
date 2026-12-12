package com.pulsecapsule.oppo

import android.content.Context
import android.content.SharedPreferences

object CapsulePrefs {
    private const val PREF_NAME = "pulse_capsule_prefs"

    const val KEY_RUNNING = "is_running"
    const val KEY_AUTO_HIDE = "auto_hide"
    const val KEY_SHOW_NOTIFS = "show_notifs"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"
    const val KEY_CAP_WIDTH = "cap_width_dp"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isAutoHide(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_HIDE, false)
    fun setAutoHide(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_AUTO_HIDE, v).apply()

    fun isShowNotifs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_NOTIFS, true)
    fun setShowNotifs(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_NOTIFS, v).apply()

    fun getPosX(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_X, 24)
    fun setPosX(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_X, v).apply()

    fun getPosY(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_Y, 12)
    fun setPosY(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_POS_Y, v).apply()

    fun getCapWidthDp(ctx: Context): Int = prefs(ctx).getInt(KEY_CAP_WIDTH, 170)
    fun setCapWidthDp(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_CAP_WIDTH, v).apply()
}
