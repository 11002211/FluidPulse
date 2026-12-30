package com.pulsecapsule.oppo

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ScrollView

class IslandHost(context: Context, attrs: AttributeSet) : FrameLayout(context,attrs) {
    var onContact: (Boolean) -> Unit = {}
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onContact(true)
        val result = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL ||
            (ev.actionMasked == MotionEvent.ACTION_DOWN && !result)) onContact(false)
        return result
    }
}

class ExpandedIsland(context: Context, attrs: AttributeSet) : ScrollView(context,attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = resources.displayMetrics.heightPixels - (64*resources.displayMetrics.density).toInt()
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) limit
            else minOf(limit,MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec,MeasureSpec.makeMeasureSpec(h.coerceAtLeast(1),MeasureSpec.AT_MOST))
    }
}
