package com.pulsecapsule.oppo.overlay

import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.annotation.MainThread
import com.pulsecapsule.oppo.AppLog

class OverlayWindowController(private val windowManager: WindowManager) {
    @Volatile
    var isAttached: Boolean = false
        private set

    var lastError: String? = null
        private set

    private var attachedView: View? = null

    private fun assertMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "OverlayWindowController işlemleri yalnızca Main thread üzerinde yapılmalıdır."
        }
    }

    @MainThread
    fun attach(view: View, params: WindowManager.LayoutParams): Boolean {
        assertMainThread()
        if (isAttached && attachedView === view) {
            return updateLayout(view, params)
        }
        if (isAttached && attachedView != null) {
            detach()
        }
        return try {
            windowManager.addView(view, params)
            attachedView = view
            isAttached = true
            lastError = null
            true
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            AppLog.e("OverlayWindowController", "addView hatası", e)
            attachedView = null
            isAttached = false
            false
        }
    }

    @MainThread
    fun updateLayout(view: View, params: WindowManager.LayoutParams): Boolean {
        assertMainThread()
        if (!isAttached || !view.isAttachedToWindow) return false
        return try {
            windowManager.updateViewLayout(view, params)
            lastError = null
            true
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            AppLog.w("OverlayWindowController", "updateViewLayout hatası: ${e.message}")
            false
        }
    }

    @MainThread
    fun detach() {
        assertMainThread()
        val v = attachedView ?: run {
            isAttached = false
            return
        }
        try {
            if (v.isAttachedToWindow) {
                windowManager.removeViewImmediate(v)
            }
        } catch (e: Exception) {
            AppLog.w("OverlayWindowController", "removeView hatası: ${e.message}")
        } finally {
            attachedView = null
            isAttached = false
        }
    }
}
