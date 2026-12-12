package com.fluidoverlay.spotify

import android.content.Context
import android.content.SharedPreferences

object OverlayPrefs {
    private const val PREF_NAME = "fluid_overlay_prefs"

    const val KEY_RUNNING = "is_running"
    const val KEY_TOUCH_THROUGH = "touch_through"
    const val KEY_SHAPE_MODE = "shape_mode"
    const val KEY_PALETTE = "palette_mode"
    const val KEY_SIZE_DP = "size_dp"
    const val KEY_OPACITY = "opacity"
    const val KEY_SENSITIVITY = "sensitivity"
    const val KEY_TARGET_FPS = "target_fps"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isTouchThrough(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TOUCH_THROUGH, false)
    fun setTouchThrough(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_TOUCH_THROUGH, value).apply()
    }

    fun getShapeMode(ctx: Context): Int = prefs(ctx).getInt(KEY_SHAPE_MODE, 0)
    fun setShapeMode(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_SHAPE_MODE, value).apply()
    }

    fun getPalette(ctx: Context): Int = prefs(ctx).getInt(KEY_PALETTE, 0)
    fun setPalette(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_PALETTE, value).apply()
    }

    fun getSizeDp(ctx: Context): Int = prefs(ctx).getInt(KEY_SIZE_DP, 240)
    fun setSizeDp(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_SIZE_DP, value).apply()
    }

    fun getOpacity(ctx: Context): Float = prefs(ctx).getFloat(KEY_OPACITY, 0.85f)
    fun setOpacity(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_OPACITY, value).apply()
    }

    fun getSensitivity(ctx: Context): Float = prefs(ctx).getFloat(KEY_SENSITIVITY, 1.5f)
    fun setSensitivity(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_SENSITIVITY, value).apply()
    }

    fun getTargetFps(ctx: Context): Int = prefs(ctx).getInt(KEY_TARGET_FPS, 40)
    fun setTargetFps(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_TARGET_FPS, value).apply()
    }

    fun getPosX(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_X, 120)
    fun getPosY(ctx: Context): Int = prefs(ctx).getInt(KEY_POS_Y, 320)
    fun setPos(ctx: Context, x: Int, y: Int) {
        prefs(ctx).edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }
}
