package com.sinjunyoung.omega.ui.game

import com.sinjunyoung.omega.core.SavedState
import java.util.concurrent.atomic.AtomicReference

/**
 * A save state passed from the core thread to the caller that asked for it. Exactly one side frees it: the caller once it
 * has [take]n it, or the core thread when the caller had already given up ([abandon]) — a state made for a save the
 * game's closing cancelled is not left unfreed (a PS2 or 3DS state is tens of megabytes of native memory).
 */
internal class StateHandoff {
    private val slot = AtomicReference<Any?>(null)

    /** On the core thread: hands [state] over, or frees it when the caller is gone. */
    fun give(state: SavedState?) {
        if (state != null && !slot.compareAndSet(null, state)) {
            state.close()
        }
    }

    /** On the caller: the state handed over, now the caller's to free; null when there was none. */
    fun take(): SavedState? = slot.getAndSet(GONE) as? SavedState

    /** On the caller, giving up: frees what was handed over, and what is handed later is freed by the core thread. */
    fun abandon() {
        (slot.getAndSet(GONE) as? SavedState)?.close()
    }

    private companion object {
        val GONE = Any()
    }
}
