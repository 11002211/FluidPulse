package com.pulsecapsule.oppo

import com.pulsecapsule.oppo.domain.EventPrivacy
import com.pulsecapsule.oppo.domain.PulseAction
import com.pulsecapsule.oppo.domain.PulseDisplayMode
import com.pulsecapsule.oppo.domain.PulseEvent
import com.pulsecapsule.oppo.domain.PulseUiState
import com.pulsecapsule.oppo.engine.PulseCoordinator
import com.pulsecapsule.oppo.engine.PulseStateReducer
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseCoreUnitTest {

    @Test
    fun `v5 reducer transitions DOT to MINI to EXPANDED and increments transitionId`() {
        val s0 = PulseUiState(mode = PulseDisplayMode.DOT, isScreenInteractive = true, isOverlayAllowed = true)
        val s1 = PulseStateReducer.reduce(s0, PulseAction.TapDot, 1000L)
        assertEquals(PulseDisplayMode.MINI, s1.mode)
        assertEquals(1L, s1.transitionId)

        val s2 = PulseStateReducer.reduce(s1, PulseAction.TapMini, 1010L)
        assertEquals(PulseDisplayMode.EXPANDED, s2.mode)
        assertEquals(2L, s2.transitionId)
    }

    @Test
    fun `v5 reducer ignores stale AutoCollapseTick and respects interaction lock`() {
        val media = PulseEvent.Media("m1", "Bak", "Pilli Bebek", isPlaying = true, createdAtElapsedMs = 1000L)
        val s0 = PulseUiState(mode = PulseDisplayMode.EXPANDED, activeEvent = media, transitionId = 5L)

        // Eski token reddedilmeli
        val stale = PulseStateReducer.reduce(s0, PulseAction.AutoCollapseTick(expectedTransitionId = 4L), 2000L)
        assertEquals(PulseDisplayMode.EXPANDED, stale.mode)

        // Kullanici dokunurken kapanmamali
        val interacting = s0.copy(isUserInteracting = true)
        val blocked = PulseStateReducer.reduce(interacting, PulseAction.AutoCollapseTick(expectedTransitionId = 5L), 2000L)
        assertEquals(PulseDisplayMode.EXPANDED, blocked.mode)

        // Sure dolunca kalici medya varsa MINI moduna donmeli (DOT degil)
        val collapsed = PulseStateReducer.reduce(s0, PulseAction.AutoCollapseTick(expectedTransitionId = 5L), 2000L)
        assertEquals(PulseDisplayMode.MINI, collapsed.mode)
    }

    @Test
    fun `v5_1 reducer restores Media when higher-priority Call ends via eventRegistry`() {
        val media = PulseEvent.Media("m1", "Song", "Artist", isPlaying = true, createdAtElapsedMs = 1000L)
        val call = PulseEvent.Call("c1", "Gelen Arama", createdAtElapsedMs = 1200L)
        val notif = PulseEvent.Notification("n1", "com.app", "Selam", isVip = false, createdAtElapsedMs = 1500L, expiresAtElapsedMs = 6500L)

        var state = PulseUiState()
        state = PulseStateReducer.reduce(state, PulseAction.OnEvent(media), 1000L)
        assertEquals("m1", state.activeEvent?.stableId)

        state = PulseStateReducer.reduce(state, PulseAction.OnEvent(call), 1200L)
        assertEquals("c1", state.activeEvent?.stableId)

        // Dusuk oncelikli bildirim aktif cagrinin ustune yazamamali
        state = PulseStateReducer.reduce(state, PulseAction.OnEvent(notif), 1500L)
        assertEquals("c1", state.activeEvent?.stableId)

        // Cagri bittiginde hala aktif medya geri yuklenmeli ve MINI moduna gecmeli
        state = PulseStateReducer.reduce(state, PulseAction.OnEventRemoved("c1"), 2000L)
        assertEquals("m1", state.activeEvent?.stableId)
        assertEquals(PulseDisplayMode.MINI, state.mode)

        // Medya kaldirilinca kayit defterinde suresi dolmamis bildirim (n1) varsa ona dusmeli
        state = PulseStateReducer.reduce(state, PulseAction.OnEventRemoved("m1"), 2500L)
        assertEquals("n1", state.activeEvent?.stableId)

        // Bildirim de kaldirilinca DOT moduna donmeli
        state = PulseStateReducer.reduce(state, PulseAction.OnEventRemoved("n1"), 2600L)
        assertNull(state.activeEvent)
        assertEquals(PulseDisplayMode.DOT, state.mode)
    }

    @Test
    fun `v5_1 paused Media with active session stays persistent across ScreenOff and ScreenOn`() {
        val pausedMedia = PulseEvent.Media(
            stableId = "m1",
            title = "Song",
            artist = "Artist",
            isPlaying = false,
            createdAtElapsedMs = 1000L,
            isSessionActive = true
        )
        assertTrue(pausedMedia.persistent)

        val s1 = PulseStateReducer.reduce(PulseUiState(), PulseAction.OnEvent(pausedMedia), 1000L)
        val sOff = PulseStateReducer.reduce(s1, PulseAction.ScreenOff, 2000L)
        assertFalse(sOff.isScreenInteractive)
        assertEquals(PulseDisplayMode.DOT, sOff.mode)
        assertNotNull(sOff.activeEvent)

        val sOn = PulseStateReducer.reduce(sOff, PulseAction.ScreenOn, 3000L)
        assertTrue(sOn.isScreenInteractive)
        assertEquals(PulseDisplayMode.MINI, sOn.mode)
    }

    @Test
    fun `v5_1 InteractionChanged false bumps transitionId for timer re-arm`() {
        val s0 = PulseUiState(mode = PulseDisplayMode.EXPANDED, isUserInteracting = true, transitionId = 3L)
        val s1 = PulseStateReducer.reduce(s0, PulseAction.InteractionChanged(false), 1000L)
        assertFalse(s1.isUserInteracting)
        assertEquals(4L, s1.transitionId)
    }

    @Test
    fun `v5_1 PulseCoordinator dispatch return value matches StateFlow value`() {
        val coord = PulseCoordinator(
            elapsedProvider = { 1000L },
            isMainThread = { true },
            dispatcher = Dispatchers.Unconfined
        )
        val returned = coord.dispatch(PulseAction.TapDot)
        assertEquals(coord.state.value, returned)
        assertEquals(PulseDisplayMode.MINI, returned.mode)
        coord.dispose()
    }

    @Test
    fun `v5_1 AppLog redactSensitive masks OTP sig nonce pairKey and URI queries`() {
        val raw = "Doğrulama kod: 482190 sig=abcdef123 nonce=xyz999 content://com.app/file?token=secret123"
        val clean = AppLog.redactSensitive(raw)
        assertFalse(clean.contains("482190"))
        assertFalse(clean.contains("abcdef123"))
        assertFalse(clean.contains("xyz999"))
        assertFalse(clean.contains("secret123"))
        assertTrue(clean.contains("[OTP-REDACTED]"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun `v5_1 EventPrivacy assigns SENSITIVE to Otp and MASK_LOCKSCREEN to Call`() {
        val otp = PulseEvent.Otp("o1", "123456", 1000L, 11000L)
        val call = PulseEvent.Call("c1", "Caller", 1000L)
        assertEquals(EventPrivacy.SENSITIVE, otp.privacy)
        assertEquals(EventPrivacy.MASK_LOCKSCREEN, call.privacy)
    }

    @Test
    fun `island themes and menu layouts stay bounded`() {
        assertEquals(14, ThemeRegistry.islandThemes.size)
        assertEquals(5, ThemeRegistry.menuLayouts.size)
        assertTrue(ThemeRegistry.getIslandTheme(99).id in 0..13)
        assertTrue(ThemeRegistry.getMenuLayout(-1).id in 0..4)
    }

    @Test
    fun `v5_2 MotionMode fromId resolves all modes and defaults safely`() {
        assertEquals(MotionMode.BALANCED, MotionMode.fromId(0))
        assertEquals(MotionMode.FLUID, MotionMode.fromId(1))
        assertEquals(MotionMode.MINIMAL, MotionMode.fromId(2))
        assertEquals(MotionMode.DYNAMIC, MotionMode.fromId(3))
        assertEquals(MotionMode.BALANCED, MotionMode.fromId(-1))
        assertEquals(MotionMode.BALANCED, MotionMode.fromId(99))
    }

    @Test
    fun `v5_2 MotionSpec differentiates modes and keeps MINIMAL lightweight`() {
        val balanced = CapsuleMotionEngine.resolveBaseSpec(MotionMode.BALANCED)
        val fluid = CapsuleMotionEngine.resolveBaseSpec(MotionMode.FLUID)
        val minimal = CapsuleMotionEngine.resolveBaseSpec(MotionMode.MINIMAL)
        val dynamic = CapsuleMotionEngine.resolveBaseSpec(MotionMode.DYNAMIC)

        assertFalse(minimal.useSpring)
        assertFalse(minimal.useStagger)
        assertFalse(minimal.useHalo)
        assertEquals(0L, minimal.staggerStepMs)
        assertEquals(0L, minimal.collapseFadeMs)

        assertTrue(fluid.useSpring && dynamic.useSpring)
        assertTrue(fluid.stiffness != dynamic.stiffness)
        assertTrue(fluid.dampingRatio != dynamic.dampingRatio)
        assertTrue(fluid.expandDurationMs > minimal.expandDurationMs)
        assertTrue(balanced.expandDurationMs > balanced.revealDurationMs)
        assertTrue(dynamic.expandDurationMs > dynamic.revealDurationMs)
    }

    @Test
    fun `v5_3 MotionGenerationTracker rejects stale callbacks after rapid open-close`() {
        val tracker = MotionGenerationTracker()
        val viewKey = 42
        val openTok = tracker.nextToken(viewKey)
        assertTrue(tracker.isCurrent(viewKey, openTok))

        // Rapid close invalidates previous open token
        val closeTok = tracker.nextToken(viewKey)
        assertFalse(tracker.isCurrent(viewKey, openTok))
        assertTrue(tracker.isCurrent(viewKey, closeTok))

        // Rapid reopen invalidates close token
        val reopenTok = tracker.nextToken(viewKey)
        assertFalse(tracker.isCurrent(viewKey, closeTok))
        assertTrue(tracker.isCurrent(viewKey, reopenTok))

        tracker.invalidate(viewKey)
        assertFalse(tracker.isCurrent(viewKey, reopenTok))
    }

    @Test
    fun `v5_3 all four MotionModes map to distinct MorphStyle geometries`() {
        val styles = MotionMode.values().map {
            CapsuleMotionEngine.resolveBaseSpec(it).morphStyle
        }.toSet()
        assertEquals(4, styles.size)
        assertEquals(MorphStyle.SOFT_EXPAND, CapsuleMotionEngine.resolveBaseSpec(MotionMode.BALANCED).morphStyle)
        assertEquals(MorphStyle.ORGANIC_CLIP, CapsuleMotionEngine.resolveBaseSpec(MotionMode.FLUID).morphStyle)
        assertEquals(MorphStyle.FADE_ONLY, CapsuleMotionEngine.resolveBaseSpec(MotionMode.MINIMAL).morphStyle)
        assertEquals(MorphStyle.STAGED_MORPH, CapsuleMotionEngine.resolveBaseSpec(MotionMode.DYNAMIC).morphStyle)
    }

    @Test
    fun `v5_3 resolveEffectiveSpec forces MINIMAL and FADE_ONLY when reducedMotion is active`() {
        for (mode in MotionMode.values()) {
            val spec = CapsuleMotionEngine.resolveEffectiveSpec(
                mode = mode,
                reducedMotion = true,
                enhancedEnabled = true,
                speedPreset = 1,
                isTablet = true
            )
            assertEquals(MotionMode.MINIMAL, spec.mode)
            assertEquals(MorphStyle.FADE_ONLY, spec.morphStyle)
            assertFalse(spec.useSpring)
            assertFalse(spec.useStagger)
            assertFalse(spec.useHalo)
        }
    }

    @Test
    fun `v5_3 tablet MotionSpec scales offsets and durations beyond phone defaults`() {
        val phone = CapsuleMotionEngine.resolveBaseSpec(MotionMode.DYNAMIC, isTablet = false)
        val tablet = CapsuleMotionEngine.resolveBaseSpec(MotionMode.DYNAMIC, isTablet = true)
        assertTrue(tablet.isTablet)
        assertTrue(tablet.expandDurationMs > phone.expandDurationMs)
        assertTrue(kotlin.math.abs(tablet.expandOffsetDp) > kotlin.math.abs(phone.expandOffsetDp))
        assertTrue(tablet.dampingRatio >= phone.dampingRatio)
    }
}
