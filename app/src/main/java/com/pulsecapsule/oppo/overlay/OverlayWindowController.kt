package com.pulsecapsule.oppo.overlay

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import com.pulsecapsule.oppo.AppLog
import java.util.function.Consumer

/** Window background blur is confined to the rounded decor. Blur-behind would blur other apps. */
class OverlayWindowController(private val wm: WindowManager) {
    private var dialog: Dialog? = null
    private var attached: View? = null
    private var blur = 0
    private var corner = 0f
    private var lastRadius = -1
    private var lastCorner = -1f
    private val listener = Consumer<Boolean> { refreshGlass() }


    fun attach(view: View, params: WindowManager.LayoutParams): Boolean {
        if (Build.VERSION.SDK_INT >= 31) {
            val host = object : Dialog(view.context, com.pulsecapsule.oppo.R.style.Theme_PulseCapsule_Overlay) {
                override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                    if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) return view.dispatchTouchEvent(ev)
                    return super.dispatchTouchEvent(ev)
                }
            }
            try {
                host.setCancelable(false)
                val window = requireNotNull(host.window)
                window.requestFeature(Window.FEATURE_NO_TITLE)
                window.setBackgroundDrawableResource(android.R.color.transparent)
                window.setType(params.type)
                host.setContentView(view, ViewGroup.LayoutParams(-2,-2))
                window.decorView.setPadding(0,0,0,0)
                window.setElevation(0f)
                window.attributes = params
                host.show()
                dialog = host
                attached = view
                runCatching { wm.addCrossWindowBlurEnabledListener(listener) }
                return true
            } catch (e: Exception) {
                runCatching { host.dismiss() }
                (view.parent as? ViewGroup)?.removeView(view)
                AppLog.w("Overlay", "Pencere yerine doğrudan katman: ${e.javaClass.simpleName}")
            }
        }
        return try {
            wm.addView(view,params)
            attached = view
            true
        } catch (e: Exception) {
            AppLog.e("Overlay","Ada eklenemedi",e)
            false
        }
    }

    fun updateLayout(view: View, params: WindowManager.LayoutParams) {
        if (attached !== view) return
        try {
            val win = dialog?.window
            if (win == null) wm.updateViewLayout(view,params) else win.attributes = params
        } catch (e: Exception) { AppLog.w("Overlay","Konum güncellenemedi: ${e.message}") }
    }

    fun setGlass(radius: Int, round: Float) {
        blur = radius
        corner = round
        refreshGlass()
    }

    private fun refreshGlass() {
        if (Build.VERSION.SDK_INT < 31) return
        val win = dialog?.window ?: return
        runCatching {
            val r = if (wm.isCrossWindowBlurEnabled) blur else 0
            if (r == lastRadius && lastCorner == corner) return
            win.setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = corner
            })
            win.setBackgroundBlurRadius(r)
            lastRadius = r
            lastCorner = corner
        }.onFailure { AppLog.w("Overlay","Sistem cam efekti kullanılamıyor") }
    }

    fun detach() {
        if (Build.VERSION.SDK_INT >= 31 && dialog != null) {
            runCatching { wm.removeCrossWindowBlurEnabledListener(listener) }
        }
        runCatching {
            if (dialog != null) dialog?.dismiss() else attached?.let { wm.removeViewImmediate(it) }
        }
        dialog = null
        attached = null
        lastRadius = -1
        lastCorner = -1f
    }
}
