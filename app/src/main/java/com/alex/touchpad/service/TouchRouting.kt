package com.alex.touchpad.service

/**
 * Pure (Android-free) routing rules for the floating touchpad. They are kept apart from the window code
 * so the ownership / pass-through decisions can be unit-tested on the JVM.
 */

/** Axis-aligned screen rectangle in raw screen pixels; right/bottom are exclusive. */
data class HitRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

enum class TouchPhase { DOWN, MOVE, POINTER_DOWN, POINTER_UP, UP, CANCEL }

/** Who owns a whole finger gesture. Decided once, on the first finger down. */
enum class TouchOwner {
    /** The pad handles the gesture. It is never forwarded to the app underneath. */
    PAD,

    /** The gesture only dismisses something (e.g. the open toolbox); nothing is forwarded anywhere. */
    CONSUMED,

    /** Not ours: the system delivers it to the app underneath, we never act on it. */
    OUTSIDE,
}

/**
 * Tracks ownership of one multi-pointer gesture. The owner is fixed at ACTION_DOWN and does not change
 * until the last pointer is up or the gesture is cancelled, so a gesture can neither start on the pad and
 * leak to the app, nor start outside and later be captured as a pad gesture.
 */
class GestureOwnership {
    private var owner: TouchOwner? = null
    var pointerCount: Int = 0
        private set

    val isActive: Boolean get() = owner != null

    /**
     * @param ownerAtDown only read on [TouchPhase.DOWN] (or when no gesture is active); ignored afterwards.
     * @return the owner this event belongs to. A event without a matching DOWN is [TouchOwner.OUTSIDE].
     */
    fun onPhase(phase: TouchPhase, ownerAtDown: TouchOwner): TouchOwner {
        when (phase) {
            TouchPhase.DOWN -> {
                // A new DOWN while a gesture is still open means we missed its UP/CANCEL: start over.
                owner = ownerAtDown
                pointerCount = 1
                return ownerAtDown
            }

            TouchPhase.POINTER_DOWN -> {
                val current = owner ?: return TouchOwner.OUTSIDE
                pointerCount++
                return current
            }

            TouchPhase.POINTER_UP -> {
                val current = owner ?: return TouchOwner.OUTSIDE
                if (pointerCount > 1) pointerCount--
                return current
            }

            TouchPhase.MOVE -> return owner ?: TouchOwner.OUTSIDE

            TouchPhase.UP, TouchPhase.CANCEL -> {
                val current = owner ?: return TouchOwner.OUTSIDE
                reset()
                return current
            }
        }
    }

    fun reset() {
        owner = null
        pointerCount = 0
    }
}

enum class LandingKind {
    /** Does not hit-test against windows (cursor moves, button release, contact markers). */
    NONE,

    /** Mouse button press / click: dispatched to the window under the cursor at that moment. */
    BUTTON,

    /** Wheel events: every event is hit-tested against the window under the cursor. */
    SCROLL,
}

object PassThroughPolicy {
    /**
     * Decides whether our overlay windows must briefly become untouchable so an injected mouse action reaches
     * the app. It is needed only when the cursor is actually over one of our windows (or a full-screen layer
     * exists). The old behaviour made the pad untouchable after *every* click and scroll tick, which let
     * finger touches fall through the pad to the app below.
     *
     * @param padPointersDown fingers currently on the pad. A wheel event must never make the window untouchable
     * under a live pad gesture, otherwise an extra finger would leak to the app: the pad keeps ownership.
     */
    fun needed(
        kind: LandingKind,
        cursorX: Float,
        cursorY: Float,
        windows: List<HitRect>,
        fullScreenLayerPresent: Boolean,
        padPointersDown: Int,
    ): Boolean {
        if (kind == LandingKind.NONE) return false
        val over = fullScreenLayerPresent ||
            cursorX.isNaN() || cursorY.isNaN() ||
            windows.any { it.contains(cursorX, cursorY) }
        if (!over) return false
        if (kind == LandingKind.SCROLL && padPointersDown > 0) return false
        return true
    }
}

/**
 * Bookkeeping for the temporary "windows ignore touches" state. Every arm gets a token and the window
 * generation it belongs to; a restore callback only takes effect if it is still the newest arm of the
 * current window generation, so an old timer can never alter a rebuilt window.
 */
class PassThroughGate {
    var active: Boolean = false
        private set
    private var generation = 0
    private var token = 0

    data class Arm(val changed: Boolean, val token: Int, val generation: Int)

    fun arm(): Arm {
        val changed = !active
        active = true
        token++
        return Arm(changed, token, generation)
    }

    /** @return true when the caller must now make the windows touchable again. */
    fun restore(armToken: Int, armGeneration: Int): Boolean {
        if (!active || armGeneration != generation || armToken != token) return false
        active = false
        return true
    }

    /** The windows were removed or rebuilt: forget the state; pending callbacks become no-ops. */
    fun invalidate() {
        generation++
        token++
        active = false
    }
}
