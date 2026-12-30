package com.pulsecapsule.oppo

import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,34], application=Application::class, qualifiers="w360dp-h800dp-mdpi")
class OverlayLifecycleTest {
    private fun settle(ms: Long = 750L) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun foregroundReleasesTouchAndRestoresCurrentSong() {
        ShadowSettings.setCanDrawOverlays(true)
        val control = Robolectric.buildService(CapsuleService::class.java)
        val service = control.get()
        CapsuleStateBus.isMainActivityForeground = true
        CapsulePrefs.setMiniIslandTheme(service, 1)
        CapsulePrefs.setExpIslandTheme(service, 11)
        control.create()
        try {
            val params = CapsuleService::class.java.getDeclaredField("params").apply { isAccessible = true }
                .get(service) as android.view.WindowManager.LayoutParams
            val root = CapsuleService::class.java.getDeclaredField("rootView").apply { isAccessible = true }
                .get(service) as View
            val blocked = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            settle()
            assertTrue(params.flags and blocked != 0)
            assertEquals(0f, params.alpha, .01f)
            CapsuleStateBus.trackTitle = "Kıyı"
            CapsuleStateBus.isPlaying = true
            CapsuleStateBus.notifyChanged()
            settle()
            CapsuleStateBus.isMainActivityForeground = false
            CapsuleStateBus.notifyChanged(false)
            settle()
            assertEquals(0, params.flags and blocked)
            assertEquals(1f, params.alpha, .01f)
            assertTrue(root.findViewById<TextView>(R.id.tvMiniText).text.contains("Kıyı"))
            val icon = root.findViewById<android.widget.ImageView>(R.id.imgMiniIcon)
            assertEquals(ThemeRegistry.getIslandTheme(1).textPrimary, icon.imageTintList?.defaultColor)
            root.findViewById<View>(R.id.layoutMini).performClick()
            settle()
            assertEquals(ThemeRegistry.getIslandTheme(11).textPrimary,
                root.findViewById<TextView>(R.id.tvExpTitle).currentTextColor)
            CapsuleStateBus.isMainActivityForeground = true
            CapsuleStateBus.notifyChanged(false)
            settle()
            assertEquals(0f, params.alpha, .01f)
            assertTrue(params.flags and blocked != 0)
            CapsulePrefs.setPreviewTouch(service, true)
            settle()
            assertEquals(1f, params.alpha, .01f)
            assertEquals(0, params.flags and blocked)
        } finally {
            CapsuleStateBus.isMainActivityForeground = false
            CapsuleStateBus.trackTitle = ""
            CapsuleStateBus.isPlaying = false
            control.destroy()
        }
    }

    @Test fun mediaInterruptionExpansionDismissalAndTeardown() {
        ShadowSettings.setCanDrawOverlays(true)
        val control=Robolectric.buildService(CapsuleService::class.java)
        val service=control.get()
        CapsulePrefs.setMotionMode(service,MotionMode.MINIMAL.id)
        control.create()
        try {
            assertTrue(CapsuleService.running)
            val root = CapsuleService::class.java.getDeclaredField("rootView").apply { isAccessible=true }.get(service) as View
            val mini = root.findViewById<View>(R.id.layoutMini)
            val row = root.findViewById<View>(R.id.layoutMiniRow)
            val expanded = root.findViewById<View>(R.id.layoutExpanded)
            CapsuleStateBus.trackTitle = "Okyanus"
            CapsuleStateBus.trackArtist = "Test"
            CapsuleStateBus.isPlaying = true
            CapsuleStateBus.notifyChanged(true,true)
            settle()
            assertEquals(View.VISIBLE,row.visibility)
            assertTrue(root.findViewById<TextView>(R.id.tvMiniText).text.contains("Okyanus"))
            CapsuleStateBus.callText = "Arama"
            CapsuleStateBus.callExpiresAt = System.currentTimeMillis()+60000L
            CapsuleStateBus.notifyChanged()
            settle()
            assertEquals("Arama",root.findViewById<TextView>(R.id.tvMiniRight).text.toString())
            mini.performClick()
            settle()
            assertEquals(View.VISIBLE,expanded.visibility)
            CapsuleStateBus.callExpiresAt = 0L
            CapsuleStateBus.notifyChanged(false)
            settle()
            assertEquals("Okyanus",root.findViewById<TextView>(R.id.tvExpTitle).text.toString())
            root.findViewById<View>(R.id.btnExpCollapse).performClick()
            settle()
            assertEquals(View.VISIBLE,row.visibility)
            CapsuleStateBus.isPlaying = false
            CapsuleStateBus.notifyChanged(false)
            settle(2500L)
            assertEquals(View.VISIBLE,root.findViewById<View>(R.id.layoutDot).visibility)
        } finally {
            control.destroy()
        }
        assertFalse(CapsuleService.running)
    }
}
