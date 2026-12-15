package com.pulsecapsule.oppo.engine

import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import com.pulsecapsule.oppo.domain.PulseAction
import com.pulsecapsule.oppo.domain.PulseDisplayMode
import com.pulsecapsule.oppo.domain.PulseUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PulseCoordinator(
    private val elapsedProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val isMainThread: () -> Boolean = { Looper.myLooper() == Looper.getMainLooper() },
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _state = MutableStateFlow(PulseUiState())
    val state: StateFlow<PulseUiState> = _state.asStateFlow()

    private var collapseJob: Job? = null
    private var autoCollapseCallback: ((PulseUiState) -> Unit)? = null
    private var autoCollapseDelayProvider: ((PulseUiState) -> Long)? = null

    fun attachAutoCollapsePolicy(
        delayProvider: (PulseUiState) -> Long,
        onCollapseTriggered: (PulseUiState) -> Unit
    ) {
        autoCollapseDelayProvider = delayProvider
        autoCollapseCallback = onCollapseTriggered
    }

    @MainThread
    fun dispatch(action: PulseAction): PulseUiState {
        check(isMainThread()) { "PulseCoordinator.dispatch() yalnızca Main thread üzerinden çağrılabilir." }
        val prev = _state.value
        val next = PulseStateReducer.reduce(prev, action, elapsedProvider())
        _state.value = next
        reconcileAutoCollapsePolicy(prev, next)
        return next
    }

    private fun reconcileAutoCollapsePolicy(prev: PulseUiState, next: PulseUiState) {
        val delayProvider = autoCollapseDelayProvider ?: return
        val callback = autoCollapseCallback ?: return
        val shouldRunTimer = next.isScreenInteractive &&
            !next.isUserInteracting &&
            when (next.mode) {
                PulseDisplayMode.EXPANDED -> true
                PulseDisplayMode.MINI -> next.activeEvent?.persistent != true
                PulseDisplayMode.DOT, PulseDisplayMode.HIDDEN -> false
            }

        if (!shouldRunTimer) {
            cancelAutoCollapse()
            return
        }

        val transitionChanged = prev.transitionId != next.transitionId ||
            prev.mode != next.mode ||
            (prev.isUserInteracting && !next.isUserInteracting)

        if (transitionChanged || collapseJob?.isActive != true) {
            scheduleAutoCollapse(delayProvider(next), callback)
        }
    }

    @MainThread
    fun scheduleAutoCollapse(delayMs: Long, onCollapseTriggered: (PulseUiState) -> Unit) {
        check(isMainThread()) { "PulseCoordinator.scheduleAutoCollapse() yalnızca Main thread üzerinden çağrılabilir." }
        collapseJob?.cancel()
        val expectedId = _state.value.transitionId
        collapseJob = scope.launch {
            delay(delayMs.coerceAtLeast(1000L))
            val before = _state.value
            val after = dispatch(PulseAction.AutoCollapseTick(expectedId))
            if (after.mode != before.mode) {
                onCollapseTriggered(after)
            }
        }
    }

    @MainThread
    fun cancelAutoCollapse() {
        collapseJob?.cancel()
        collapseJob = null
    }

    fun dispose() {
        cancelAutoCollapse()
        autoCollapseCallback = null
        autoCollapseDelayProvider = null
        scope.cancel()
    }
}
