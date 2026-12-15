package com.pulsecapsule.oppo.engine

import com.pulsecapsule.oppo.domain.PulseAction
import com.pulsecapsule.oppo.domain.PulseDisplayMode
import com.pulsecapsule.oppo.domain.PulseEvent
import com.pulsecapsule.oppo.domain.PulseUiState

object PulseStateReducer {

    fun isEventActive(event: PulseEvent?, nowElapsedMs: Long): Boolean {
        if (event == null) return false
        val exp = event.expiresAtElapsedMs ?: return true
        return exp > nowElapsedMs
    }

    private fun pruneRegistry(registry: Map<String, PulseEvent>, nowElapsedMs: Long): Map<String, PulseEvent> {
        if (registry.isEmpty()) return emptyMap()
        return registry.filterValues { isEventActive(it, nowElapsedMs) }
    }

    private fun pickHighestPriority(registry: Map<String, PulseEvent>): PulseEvent? {
        return registry.values.maxWithOrNull(
            compareBy<PulseEvent> { it.priority }.thenBy { it.createdAtElapsedMs }
        )
    }

    fun reduce(state: PulseUiState, action: PulseAction, nowElapsedMs: Long): PulseUiState {
        return when (action) {
            is PulseAction.OverlayPermissionChanged -> {
                if (!action.allowed) {
                    state.copy(
                        isOverlayAllowed = false,
                        mode = PulseDisplayMode.HIDDEN,
                        transitionId = state.transitionId + 1L
                    )
                } else {
                    val nextMode = if (state.mode == PulseDisplayMode.HIDDEN) PulseDisplayMode.DOT else state.mode
                    state.copy(
                        isOverlayAllowed = true,
                        mode = nextMode,
                        transitionId = if (nextMode != state.mode) state.transitionId + 1L else state.transitionId
                    )
                }
            }

            is PulseAction.ServiceActiveChanged -> {
                state.copy(isServiceActive = action.active)
            }

            is PulseAction.EcoModeChanged -> {
                state.copy(isEcoMode = action.eco)
            }

            is PulseAction.InteractionChanged -> {
                if (state.isUserInteracting == action.interacting) {
                    state
                } else {
                    state.copy(
                        isUserInteracting = action.interacting,
                        transitionId = state.transitionId + 1L
                    )
                }
            }

            is PulseAction.ScreenOff -> {
                // Görsel animasyon/sunum durur ancak aktif olay kayıt defteri korunur
                state.copy(
                    isScreenInteractive = false,
                    isUserInteracting = false,
                    mode = PulseDisplayMode.DOT,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.ScreenOn -> {
                val pruned = pruneRegistry(state.eventRegistry, nowElapsedMs)
                val active = pickHighestPriority(pruned)
                    ?: state.activeEvent?.takeIf { isEventActive(it, nowElapsedMs) }
                val nextMode = if (active != null && active.persistent) PulseDisplayMode.MINI else PulseDisplayMode.DOT
                state.copy(
                    isScreenInteractive = true,
                    eventRegistry = pruned,
                    activeEvent = active,
                    mode = nextMode,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.OnEvent -> {
                val pruned = pruneRegistry(state.eventRegistry, nowElapsedMs).toMutableMap()
                val incoming = action.event
                if (isEventActive(incoming, nowElapsedMs)) {
                    pruned[incoming.stableId] = incoming
                }
                val current = state.activeEvent?.takeIf { isEventActive(it, nowElapsedMs) }
                val shouldPreempt = current == null ||
                    current.stableId == incoming.stableId ||
                    incoming.priority >= current.priority

                if (!shouldPreempt) {
                    // Düşük öncelikli olay aktif yüksek öncelikli olayı kesmez; ancak kayıt defterinde saklanır
                    return state.copy(eventRegistry = pruned)
                }

                val nextMode = when {
                    !state.isScreenInteractive -> PulseDisplayMode.DOT
                    state.mode == PulseDisplayMode.HIDDEN -> PulseDisplayMode.HIDDEN
                    state.mode == PulseDisplayMode.EXPANDED -> PulseDisplayMode.EXPANDED
                    action.autoRevealMini -> PulseDisplayMode.MINI
                    else -> state.mode
                }
                state.copy(
                    eventRegistry = pruned,
                    activeEvent = incoming,
                    mode = nextMode,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.OnEventRemoved -> {
                val pruned = pruneRegistry(state.eventRegistry, nowElapsedMs).toMutableMap()
                val hadInRegistry = pruned.remove(action.stableId) != null
                val cur = state.activeEvent
                if (cur?.stableId != action.stableId) {
                    return if (hadInRegistry) state.copy(eventRegistry = pruned) else state
                }
                val fallback = pickHighestPriority(pruned)
                val nextMode = when {
                    !state.isScreenInteractive -> PulseDisplayMode.DOT
                    state.mode == PulseDisplayMode.HIDDEN -> PulseDisplayMode.HIDDEN
                    fallback != null && fallback.persistent -> PulseDisplayMode.MINI
                    fallback != null -> state.mode
                    else -> PulseDisplayMode.DOT
                }
                state.copy(
                    eventRegistry = pruned,
                    activeEvent = fallback,
                    mode = nextMode,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.TapDot -> {
                if (!state.isScreenInteractive || state.mode == PulseDisplayMode.HIDDEN) return state
                state.copy(
                    mode = PulseDisplayMode.MINI,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.TapMini -> {
                if (!state.isScreenInteractive || state.mode == PulseDisplayMode.HIDDEN) return state
                state.copy(
                    mode = PulseDisplayMode.EXPANDED,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.CollapseToMini -> {
                if (state.mode == PulseDisplayMode.HIDDEN) return state
                state.copy(
                    mode = PulseDisplayMode.MINI,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.CollapseToDot, is PulseAction.UserDismiss -> {
                if (state.mode == PulseDisplayMode.HIDDEN) return state
                state.copy(
                    mode = PulseDisplayMode.DOT,
                    transitionId = state.transitionId + 1L
                )
            }

            is PulseAction.AutoCollapseTick -> {
                if (action.expectedTransitionId != state.transitionId) return state
                if (state.isUserInteracting) return state
                val pruned = pruneRegistry(state.eventRegistry, nowElapsedMs)
                val active = pickHighestPriority(pruned)
                    ?: state.activeEvent?.takeIf { isEventActive(it, nowElapsedMs) }
                when (state.mode) {
                    PulseDisplayMode.EXPANDED -> {
                        val target = if (active != null && active.persistent) PulseDisplayMode.MINI else PulseDisplayMode.DOT
                        state.copy(
                            mode = target,
                            eventRegistry = pruned,
                            activeEvent = active,
                            transitionId = state.transitionId + 1L
                        )
                    }
                    PulseDisplayMode.MINI -> {
                        if (active != null && active.persistent) {
                            if (pruned != state.eventRegistry || active != state.activeEvent) {
                                state.copy(eventRegistry = pruned, activeEvent = active)
                            } else {
                                state
                            }
                        } else {
                            state.copy(
                                mode = PulseDisplayMode.DOT,
                                eventRegistry = pruned,
                                activeEvent = active,
                                transitionId = state.transitionId + 1L
                            )
                        }
                    }
                    PulseDisplayMode.DOT, PulseDisplayMode.HIDDEN -> state
                }
            }
        }
    }
}
