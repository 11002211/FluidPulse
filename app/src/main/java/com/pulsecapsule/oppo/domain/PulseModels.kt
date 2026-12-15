package com.pulsecapsule.oppo.domain

enum class PulseDisplayMode {
    HIDDEN,
    DOT,
    MINI,
    EXPANDED
}

enum class EventPrivacy {
    PUBLIC,
    MASK_LOCKSCREEN,
    SENSITIVE
}

sealed class PulseEvent(
    open val stableId: String,
    open val priority: Int,
    open val createdAtElapsedMs: Long,
    open val expiresAtElapsedMs: Long?,
    open val persistent: Boolean,
    open val privacy: EventPrivacy = EventPrivacy.PUBLIC
) {
    data class Call(
        override val stableId: String,
        val title: String,
        override val createdAtElapsedMs: Long,
        override val expiresAtElapsedMs: Long? = null
    ) : PulseEvent(stableId, priority = 100, createdAtElapsedMs, expiresAtElapsedMs, persistent = true, privacy = EventPrivacy.MASK_LOCKSCREEN)

    data class Timer(
        override val stableId: String,
        val endAtElapsedMs: Long,
        override val createdAtElapsedMs: Long
    ) : PulseEvent(stableId, priority = 85, createdAtElapsedMs, expiresAtElapsedMs = endAtElapsedMs, persistent = true)

    data class Media(
        override val stableId: String,
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        override val createdAtElapsedMs: Long,
        val isSessionActive: Boolean = true
    ) : PulseEvent(
        stableId = stableId,
        priority = 75,
        createdAtElapsedMs = createdAtElapsedMs,
        expiresAtElapsedMs = null,
        persistent = isPlaying || isSessionActive
    )

    data class LiveActivity(
        override val stableId: String,
        val title: String,
        val sub: String,
        val kind: Int,
        override val createdAtElapsedMs: Long,
        override val expiresAtElapsedMs: Long
    ) : PulseEvent(stableId, priority = 70, createdAtElapsedMs, expiresAtElapsedMs, persistent = true)

    data class Otp(
        override val stableId: String,
        val code: String,
        override val createdAtElapsedMs: Long,
        override val expiresAtElapsedMs: Long
    ) : PulseEvent(stableId, priority = 68, createdAtElapsedMs, expiresAtElapsedMs, persistent = false, privacy = EventPrivacy.SENSITIVE)

    data class SystemBadge(
        override val stableId: String,
        val label: String,
        override val createdAtElapsedMs: Long,
        override val expiresAtElapsedMs: Long
    ) : PulseEvent(stableId, priority = 50, createdAtElapsedMs, expiresAtElapsedMs, persistent = false)

    data class Notification(
        override val stableId: String,
        val pkg: String,
        val title: String,
        val isVip: Boolean,
        override val createdAtElapsedMs: Long,
        override val expiresAtElapsedMs: Long
    ) : PulseEvent(
        stableId,
        priority = if (isVip) 65 else 30,
        createdAtElapsedMs,
        expiresAtElapsedMs,
        persistent = false,
        privacy = EventPrivacy.MASK_LOCKSCREEN
    )
}

data class PulseUiState(
    val mode: PulseDisplayMode = PulseDisplayMode.DOT,
    val activeEvent: PulseEvent? = null,
    val eventRegistry: Map<String, PulseEvent> = emptyMap(),
    val transitionId: Long = 0L,
    val isScreenInteractive: Boolean = true,
    val isUserInteracting: Boolean = false,
    val isOverlayAllowed: Boolean = false,
    val isServiceActive: Boolean = false,
    val isEcoMode: Boolean = false
)

sealed class PulseAction {
    data class OnEvent(val event: PulseEvent, val autoRevealMini: Boolean = true) : PulseAction()
    data class OnEventRemoved(val stableId: String) : PulseAction()
    data object TapDot : PulseAction()
    data object TapMini : PulseAction()
    data object CollapseToMini : PulseAction()
    data object CollapseToDot : PulseAction()
    data object UserDismiss : PulseAction()
    data object ScreenOff : PulseAction()
    data object ScreenOn : PulseAction()
    data class InteractionChanged(val interacting: Boolean) : PulseAction()
    data class OverlayPermissionChanged(val allowed: Boolean) : PulseAction()
    data class EcoModeChanged(val eco: Boolean) : PulseAction()
    data class ServiceActiveChanged(val active: Boolean) : PulseAction()
    data class AutoCollapseTick(val expectedTransitionId: Long) : PulseAction()
}
