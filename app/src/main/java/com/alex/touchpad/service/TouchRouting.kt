package com.alex.touchpad.service

data class HitRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

enum class TouchPhase { DOWN, MOVE, POINTER_DOWN, POINTER_UP, UP, CANCEL }

enum class TouchOwner {
    PAD,

    CONSUMED,

    OUTSIDE,
}

class GestureOwnership {
    private var owner: TouchOwner? = null
    var pointerCount: Int = 0
        private set

    val isActive: Boolean get() = owner != null

    fun onPhase(phase: TouchPhase, ownerAtDown: TouchOwner): TouchOwner {
        when (phase) {
            TouchPhase.DOWN -> {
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
    NONE,

    BUTTON,

    SCROLL,
}

object PassThroughPolicy {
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

    fun restore(armToken: Int, armGeneration: Int): Boolean {
        if (!active || armGeneration != generation || armToken != token) return false
        active = false
        return true
    }

    fun invalidate() {
        generation++
        token++
        active = false
    }
}
