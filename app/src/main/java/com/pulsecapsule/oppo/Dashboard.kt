package com.pulsecapsule.oppo

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton

class Dashboard(private val screen: Activity) {
    private val d = screen.resources.displayMetrics.density
    private fun px(value: Int) = (value*d).toInt()
    private val icons = intArrayOf(R.drawable.ic_vec_capsule,R.drawable.ic_vec_devices,
        R.drawable.ic_vec_sensors,R.drawable.ic_vec_settings)
    private val nav = intArrayOf(R.id.navBattery,R.id.navDevices,R.id.navSensors,R.id.navSettings)
    private val captions = arrayOf("Ada ve pil","Cihazlar","Sensörler","Ayarlar")

    fun select(index: Int) {
        val palette = ThemeRegistry.getInAppTheme(screen,CapsulePrefs.getThemeId(screen))
        screen.findViewById<TextView>(R.id.tvAppHeaderSub).text = captions[index]
        nav.forEachIndexed { i,id ->
            val active = index == i
            val ink = if (active) palette.accentColor else palette.textSecondary
            val pill = GradientDrawable().apply {
                cornerRadius = px(19).toFloat()
                setColor(if (active) ColorUtils.blendARGB(palette.barColor,ink,.16f) else 0)
            }
            screen.findViewById<Button>(id).apply {
                isSelected = active
                backgroundTintList = null
                background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink,48)),pill,null)
                setTextColor(ink)
                val icon = requireNotNull(context.getDrawable(icons[i])).mutate()
                icon.setBounds(0,0,px(22),px(22))
                icon.setTint(ink)
                setCompoundDrawables(null,icon,null,null)
                compoundDrawablePadding = px(3)
                stateListAnimator = null
                elevation = 0f
            }
        }
    }

    fun highlightProfile() {
        val motion = MotionMode.fromId(CapsulePrefs.getMotionMode(screen))
        val glass = CapsulePrefs.isLiquidGlass(screen)
        val animate = CapsulePrefs.isExperimentalAnim(screen)
        val current = when {
            glass && animate && motion == MotionMode.FLUID -> R.id.btnProfileTabletShow
            !glass && !animate && motion == MotionMode.MINIMAL ->
                if (CapsulePrefs.getGlowLevel(screen) == 0) R.id.btnProfileEco else R.id.btnProfileMinimal
            else -> View.NO_ID
        }
        val theme = ThemeRegistry.getInAppTheme(screen, CapsulePrefs.getThemeId(screen))
        for (id in intArrayOf(R.id.btnProfileMinimal, R.id.btnProfileTabletShow, R.id.btnProfileEco)) {
            val button = screen.findViewById<Button>(id)
            val selected = current == id
            button.isSelected = selected
            button.setTextColor(if (selected) theme.accentColor else theme.textPrimary)
            val fill = if (selected) ColorUtils.blendARGB(theme.cardColor, theme.accentColor, .14f) else theme.surfaceElevated
            button.backgroundTintList = ColorStateList.valueOf(fill)
            if (button is MaterialButton) {
                button.strokeWidth = if (selected) px(1).coerceAtLeast(1) else 0
                button.strokeColor = ColorStateList.valueOf(theme.accentColor)
            }
        }
    }

    fun arrange(mode: Int, spec: InAppThemeSpec) {
        val available = screen.resources.configuration.screenWidthDp
        val wide = available >= 810
        val dense = mode == 2
        val bento = mode == 1
        fun pair(id: Int, columns: Boolean) {
            val row = screen.findViewById<LinearLayout>(id)
            row.orientation = if (columns) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            for (i in 0 until row.childCount) {
                val v = row.getChildAt(i)
                val lp = v.layoutParams as LinearLayout.LayoutParams
                lp.width = if (columns) 0 else LinearLayout.LayoutParams.MATCH_PARENT
                lp.weight = if (columns) 1f else 0f
                lp.marginEnd = if (columns && i == 0) px(12) else 0
                lp.bottomMargin = px(if (dense) 6 else 12)
                v.layoutParams = lp
            }
        }
        pair(R.id.dashboardPair,wide && mode != 4)
        pair(R.id.devicePair,wide || bento)
        pair(R.id.sensorPair,wide || bento && available >= 540)
        screen.findViewById<BatteryChartView>(R.id.batteryChartView).palette(spec)
        val preview = screen.findViewById<View>(R.id.homeStudio)
        preview.layoutParams = preview.layoutParams.apply {
            height = px(when { dense -> 128; bento -> 186; else -> 162 })
        }
        val show = if (mode == 4) View.GONE else View.VISIBLE
        for (id in listOf(R.id.historyColumns,R.id.historyControls,R.id.historyFeed,R.id.chartLegend)) {
            screen.findViewById<View>(id).visibility = show
        }
        val row = screen.findViewById<LinearLayout>(R.id.profileRow)
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as Button
            val icon = if (bento) when (i) {
                0 -> R.drawable.ic_vec_focus
                1 -> R.drawable.ic_vec_spark
                else -> R.drawable.ic_vec_battery
            } else 0
            button.setCompoundDrawablesWithIntrinsicBounds(0,icon,0,0)
            button.compoundDrawablePadding = px(4)
            button.compoundDrawableTintList = ColorStateList.valueOf(spec.accentColor)
            button.minHeight = px(if (bento) 70 else if (dense) 40 else 48)
        }
        highlightProfile()
        screen.findViewById<View>(R.id.topHeaderBar).setBackgroundColor(spec.bgColor)
        screen.findViewById<View>(R.id.rootMainBg).background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(spec.bgColor,
                ColorUtils.blendARGB(spec.bgColor,spec.accentColor,if (mode==3) .13f else .035f),spec.bgColor))
    }

    fun button(button: Button,mode: Int,spec: InAppThemeSpec) {
        if (button !is MaterialButton || button.id in nav || button.background == null) return
        button.stateListAnimator = null
        button.elevation = 0f
        button.cornerRadius = px(when(mode) { 1 -> 18; 2 -> 9; 3 -> 32; else -> 14 })
        button.rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(spec.accentColor,65))
        if (mode==2) button.minHeight = px(40)
        else if (button.id != R.id.btnOpenGuide) button.minHeight = px(48)
    }
}
