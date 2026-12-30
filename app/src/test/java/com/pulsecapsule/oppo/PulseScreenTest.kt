package com.pulsecapsule.oppo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PulseScreenTest {
    private fun render(view: View, w: Int, h: Int, name: String) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        view.layout(0,0,w,h)
        val pixels=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(pixels))
        System.getProperty("pulse.screens")?.let { folder ->
            java.io.File(folder,"$name.png").outputStream().use {
                pixels.compress(Bitmap.CompressFormat.PNG,100,it)
            }
        }
        pixels.recycle()
    }

    private fun settle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        .idleFor(java.time.Duration.ofMillis(650))

    private fun exercise(w: Int,h: Int,tablet: Boolean) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val root = requireNotNull(activity.findViewById<View>(R.id.rootMainBg))
        assertEquals(tablet,activity.findViewById<View>(R.id.tabletNavRail)!=null)
        settle()
        render(root,w,h,"home$w")
        root.findViewById<View>(R.id.homeStudio).performClick()
        val tabs = listOf(R.id.tabDevices,R.id.tabSensors,R.id.tabSettings)
        listOf(R.id.navDevices,R.id.navSensors,R.id.navSettings).forEachIndexed { i,nav ->
            root.findViewById<View>(nav).performClick()
            settle()
            val tab = root.findViewById<View>(tabs[i])
            assertEquals(View.VISIBLE,tab.visibility)
            render(root,w,h,"tab${i}_$w")
            assertEquals(1f,tab.alpha,.01f)
            assertTrue(tab.width>0 && tab.height>0)
        }
        val search = root.findViewById<EditText>(R.id.etSearchSettings)
        search.setText("buzlanma")
        assertEquals(View.VISIBLE,root.findViewById<SeekBar>(R.id.seekFrost).visibility)
        search.setText("")
        root.findViewById<View>(R.id.navBattery).performClick()
        settle()
        repeat(8) { root.findViewById<View>(R.id.btnStartTour).performClick(); settle() }
        assertEquals(View.GONE,root.findViewById<View>(R.id.tvTourBanner).visibility)
        for (mode in 0..4) {
            CapsulePrefs.setMenuLayoutMode(activity,mode)
            Dashboard(activity).arrange(mode,ThemeRegistry.getInAppTheme(activity,0))
            render(root,w,h,"layout${mode}_$w")
            val pair=root.findViewById<LinearLayout>(R.id.dashboardPair)
            assertTrue(pair.getChildAt(0).width>0)
        }
        controller.pause().stop().destroy()
    }

    @Test @Config(qualifiers="w360dp-h800dp-mdpi")
    fun phone() = exercise(360,800,false)

    @Test @Config(qualifiers="sw840dp-w1280dp-h840dp-mdpi")
    fun tablet() = exercise(1280,840,true)

    @Test @Config(qualifiers="w360dp-h800dp-mdpi")
    fun rotationPreservesDraftsAndSeparatePositionSettings() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val host = controller.get()
            val draft = host.findViewById<EditText>(R.id.etVipKeywords)
            draft.setText("Deneme")
            host.findViewById<View>(R.id.btnProfileEco).performClick()
            assertTrue(host.findViewById<View>(R.id.btnProfileEco).isSelected)
            host.findViewById<View>(R.id.btnProfileTabletShow).performClick()
            assertTrue(host.findViewById<View>(R.id.btnProfileTabletShow).isSelected)
            assertFalse(host.findViewById<View>(R.id.btnProfileEco).isSelected)
            CapsulePrefs.setPosX(host, 30, false)
            CapsulePrefs.setPosX(host, 168, true)
            val config = android.content.res.Configuration(host.resources.configuration)
            config.orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE
            config.screenWidthDp = 800
            config.screenHeightDp = 360
            controller.configurationChange(config)
            settle()
            val activity = controller.get()
            assertEquals(168, activity.findViewById<SeekBar>(R.id.seekPosX).progress)
            activity.findViewById<View>(R.id.btnCenterCapsule).performClick()
            assertEquals(30, CapsulePrefs.getPosX(activity, false))
            assertEquals("Deneme", activity.findViewById<EditText>(R.id.etVipKeywords).text.toString())
            val summary = activity.findViewById<android.widget.TextView>(R.id.tvLocalDeviceSummary)
            assertFalse(summary.text.contains("%-1"))
            render(activity.findViewById(R.id.rootMainBg),800,360,"rotated")
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun blackSurfacesAreOpaqueAndGlassRetainsTextContrast() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(290, 80, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (theme in ThemeRegistry.islandThemes) {
            CapsulePrefs.setMiniIslandTheme(context, theme.id)
            for (glass in listOf(false, true)) {
                val surface = SafeSystemBridge.buildCapsuleBackground(context, theme.borderColors, 22f, 1, glass, 45, false)
                surface.setBounds(0, 0, 290, 80)
                canvas.drawColor(if (theme.isLight) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                surface.draw(canvas)
                val pixel = bitmap.getPixel(145,40)
                if (theme.id == 0) assertEquals(android.graphics.Color.BLACK, pixel)
                val contrast = androidx.core.graphics.ColorUtils.calculateContrast(theme.textPrimary, pixel)
                assertTrue("${theme.name} glass=$glass contrast=$contrast", contrast >= 4.5)
            }
        }
        bitmap.recycle()
    }

    @Test fun inflateAndDrawEveryIslandTheme() {
        val context = android.view.ContextThemeWrapper(org.robolectric.RuntimeEnvironment.getApplication(),R.style.Theme_PulseCapsule)
        val root=LayoutInflater.from(context).inflate(R.layout.overlay_capsule,null) as IslandHost
        root.findViewById<View>(R.id.layoutDot).visibility=View.GONE
        val body=root.findViewById<ExpandedIsland>(R.id.layoutExpanded)
        body.visibility=View.VISIBLE
        ThemeRegistry.islandThemes.forEach {
            CapsulePrefs.setExpIslandTheme(context,it.id)
            body.background=SafeSystemBridge.buildCapsuleBackground(context,it.borderColors,26f,1,true,45,false,0,true)
            render(root,356,340,"island${it.id}")
        }
    }
}
