package com.alex.touchpad.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchRoutingTest {

    // ---- GestureOwnership -------------------------------------------------------------------

    @Test
    fun touchInsidePad_isOwnedByPad_forTheWholeGesture() {
        val g = GestureOwnership()
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.DOWN, TouchOwner.PAD))
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.MOVE, TouchOwner.OUTSIDE)) // area argument is ignored after DOWN
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.POINTER_DOWN, TouchOwner.OUTSIDE))
        assertEquals(2, g.pointerCount)
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.POINTER_UP, TouchOwner.OUTSIDE))
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.UP, TouchOwner.OUTSIDE))
        assertFalse(g.isActive)
    }

    @Test
    fun gestureStartedOutside_isNeverCapturedByPad_evenIfItMovesOntoIt() {
        val g = GestureOwnership()
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.DOWN, TouchOwner.OUTSIDE))
        // Later events claim "PAD" area but ownership was decided at DOWN.
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.MOVE, TouchOwner.PAD))
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.POINTER_DOWN, TouchOwner.PAD))
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.UP, TouchOwner.PAD))
    }

    @Test
    fun gestureStartedOnPad_neverLeaksToOutside() {
        val g = GestureOwnership()
        g.onPhase(TouchPhase.DOWN, TouchOwner.PAD)
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.MOVE, TouchOwner.OUTSIDE))
    }

    @Test
    fun eventsWithoutMatchingDown_areOutside() {
        val g = GestureOwnership()
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.MOVE, TouchOwner.PAD))
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.UP, TouchOwner.PAD))
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.POINTER_DOWN, TouchOwner.PAD))
    }

    @Test
    fun cancel_releasesOwnershipAndAllowsNewGesture() {
        val g = GestureOwnership()
        g.onPhase(TouchPhase.DOWN, TouchOwner.PAD)
        g.onPhase(TouchPhase.POINTER_DOWN, TouchOwner.PAD)
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.CANCEL, TouchOwner.PAD))
        assertFalse(g.isActive)
        assertEquals(0, g.pointerCount)
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.MOVE, TouchOwner.PAD)) // stale event after cancel
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.DOWN, TouchOwner.OUTSIDE))
    }

    @Test
    fun toolboxDismissTouch_isConsumedWholly_notForwardedToPadOrApp() {
        val g = GestureOwnership()
        // Toolbox was open at DOWN: the whole gesture only dismisses it.
        assertEquals(TouchOwner.CONSUMED, g.onPhase(TouchPhase.DOWN, TouchOwner.CONSUMED))
        // The toolbox is closed by now, but the gesture stays consumed and never becomes a pad gesture.
        assertEquals(TouchOwner.CONSUMED, g.onPhase(TouchPhase.MOVE, TouchOwner.PAD))
        assertEquals(TouchOwner.CONSUMED, g.onPhase(TouchPhase.UP, TouchOwner.PAD))
        // The next touch is a normal pad gesture again.
        assertEquals(TouchOwner.PAD, g.onPhase(TouchPhase.DOWN, TouchOwner.PAD))
    }

    @Test
    fun missedUp_newDownStartsFresh() {
        val g = GestureOwnership()
        g.onPhase(TouchPhase.DOWN, TouchOwner.PAD)
        assertEquals(TouchOwner.OUTSIDE, g.onPhase(TouchPhase.DOWN, TouchOwner.OUTSIDE))
        assertEquals(1, g.pointerCount)
    }

    // ---- PassThroughPolicy ------------------------------------------------------------------

    private val pad = HitRect(100, 1000, 700, 1500)
    private val toolbox = HitRect(100, 700, 700, 900)

    @Test
    fun clickWithCursorAwayFromWindows_doesNotTouchWindowFlags() {
        assertFalse(PassThroughPolicy.needed(LandingKind.BUTTON, 50f, 50f, listOf(pad, toolbox), false, 0))
    }

    @Test
    fun clickWithCursorOverPad_opensPassThrough() {
        assertTrue(PassThroughPolicy.needed(LandingKind.BUTTON, 300f, 1200f, listOf(pad), false, 0))
    }

    @Test
    fun clickWithCursorOverToolbox_opensPassThrough() {
        assertTrue(PassThroughPolicy.needed(LandingKind.BUTTON, 300f, 800f, listOf(pad, toolbox), false, 0))
    }

    @Test
    fun rectEdges_rightAndBottomAreExclusive() {
        assertTrue(pad.contains(100f, 1000f))
        assertFalse(pad.contains(700f, 1200f))
        assertFalse(pad.contains(300f, 1500f))
    }

    @Test
    fun fullScreenLayer_alwaysNeedsPassThroughForClicks() {
        assertTrue(PassThroughPolicy.needed(LandingKind.BUTTON, 5f, 5f, emptyList(), true, 0))
    }

    @Test
    fun nonLandingActions_neverOpenPassThrough() {
        assertFalse(PassThroughPolicy.needed(LandingKind.NONE, 300f, 1200f, listOf(pad), true, 0))
    }

    @Test
    fun scrollWhilePadFingersDown_doesNotMakePadUntouchable() {
        // Otherwise a second finger of a two-finger scroll would fall through to the app.
        assertFalse(PassThroughPolicy.needed(LandingKind.SCROLL, 300f, 1200f, listOf(pad), false, 2))
        assertTrue(PassThroughPolicy.needed(LandingKind.SCROLL, 300f, 1200f, listOf(pad), false, 0))
    }

    @Test
    fun clickWhileHoldDragFingerDown_stillGetsThrough() {
        // Hold-to-drag presses the left button while the finger is on the pad.
        assertTrue(PassThroughPolicy.needed(LandingKind.BUTTON, 300f, 1200f, listOf(pad), false, 1))
    }

    @Test
    fun unknownCursor_isTreatedAsOverWindow() {
        assertTrue(PassThroughPolicy.needed(LandingKind.BUTTON, Float.NaN, Float.NaN, listOf(pad), false, 0))
    }

    // ---- PassThroughGate --------------------------------------------------------------------

    @Test
    fun gate_restoreAfterArm_makesTouchableAgain() {
        val gate = PassThroughGate()
        val arm = gate.arm()
        assertTrue(arm.changed)
        assertTrue(gate.active)
        assertTrue(gate.restore(arm.token, arm.generation))
        assertFalse(gate.active)
    }

    @Test
    fun gate_rearmKeepsStateOpen_onlyNewestTimerRestores() {
        val gate = PassThroughGate()
        val first = gate.arm()
        val second = gate.arm()
        assertFalse(second.changed)
        assertFalse(gate.restore(first.token, first.generation)) // superseded timer
        assertTrue(gate.active)
        assertTrue(gate.restore(second.token, second.generation))
    }

    @Test
    fun gate_oldCallbackCannotCorruptRebuiltWindow() {
        val gate = PassThroughGate()
        val old = gate.arm()
        gate.invalidate() // window rebuilt / removed / service stopped
        assertFalse(gate.active)
        val fresh = gate.arm() // new window gets its own pass-through
        assertTrue(fresh.changed)
        assertFalse(gate.restore(old.token, old.generation)) // stale timer is a no-op
        assertTrue(gate.active)
        assertTrue(gate.restore(fresh.token, fresh.generation))
    }

    @Test
    fun gate_staleCallbackAfterTeardown_isNoOp() {
        val gate = PassThroughGate()
        val arm = gate.arm()
        gate.invalidate()
        assertFalse(gate.restore(arm.token, arm.generation))
        assertFalse(gate.active)
    }

    @Test
    fun gate_doubleRestore_onlyFirstWins() {
        val gate = PassThroughGate()
        val arm = gate.arm()
        assertTrue(gate.restore(arm.token, arm.generation))
        assertFalse(gate.restore(arm.token, arm.generation))
    }
}
