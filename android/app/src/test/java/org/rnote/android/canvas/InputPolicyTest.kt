package org.rnote.android.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rnote.android.editor.InputMode

class InputPolicyTest {
    @Test
    fun stylusDrawsInBothModes() {
        assertEquals(
            InputAction.DRAW,
            InputPolicy.action(PointerKind.STYLUS, InputMode.FINGER_PAN_PENCIL_DRAW, 1),
        )
        assertEquals(
            InputAction.DRAW,
            InputPolicy.action(PointerKind.STYLUS, InputMode.FINGER_AND_PENCIL_DRAW, 1),
        )
    }

    @Test
    fun mouseAlwaysDraws() {
        assertEquals(
            InputAction.DRAW,
            InputPolicy.action(PointerKind.MOUSE, InputMode.FINGER_PAN_PENCIL_DRAW, 1),
        )
        assertEquals(
            InputAction.DRAW,
            InputPolicy.action(PointerKind.MOUSE, InputMode.FINGER_AND_PENCIL_DRAW, 1),
        )
    }

    @Test
    fun mouseButtonsAndSpaceFollowTheDesktop() {
        assertEquals(
            InputAction.DRAW,
            InputPolicy.gestureAction(
                PointerKind.MOUSE, InputMode.FINGER_PAN_PENCIL_DRAW, 1,
                PointerButton.PRIMARY, false,
            ),
        )
        assertEquals(
            InputAction.NAVIGATE,
            InputPolicy.gestureAction(
                PointerKind.MOUSE, InputMode.FINGER_PAN_PENCIL_DRAW, 1,
                PointerButton.TERTIARY, false,
            ),
        )
        assertEquals(
            InputAction.IGNORE,
            InputPolicy.gestureAction(
                PointerKind.MOUSE, InputMode.FINGER_PAN_PENCIL_DRAW, 1,
                PointerButton.SECONDARY, false,
            ),
        )
        assertEquals(
            InputAction.NAVIGATE,
            InputPolicy.gestureAction(
                PointerKind.STYLUS, InputMode.FINGER_PAN_PENCIL_DRAW, 1,
                PointerButton.PRIMARY, true,
            ),
        )
        assertEquals(
            InputAction.DRAW,
            InputPolicy.gestureAction(
                PointerKind.STYLUS, InputMode.FINGER_PAN_PENCIL_DRAW, 1,
                PointerButton.PRIMARY, false,
            ),
        )
    }

    @Test
    fun wheelPansAndCtrlWheelZooms() {
        val pan = InputPolicy.wheel(ctrl = false, shift = false, 0f, 2f, 30f)
        assertEquals(1f, pan.zoomFactor, 0.001f)
        assertEquals(0f, pan.panX, 0.001f)
        assertEquals(-60f, pan.panY, 0.001f)

        val sideways = InputPolicy.wheel(ctrl = false, shift = true, 0f, 2f, 30f)
        assertEquals(60f, sideways.panX, 0.001f)
        assertEquals(0f, sideways.panY, 0.001f)

        val zoomIn = InputPolicy.wheel(ctrl = true, shift = false, 0f, 1f, 30f)
        assertTrue(zoomIn.zoomFactor > 1f)
        assertEquals(0f, zoomIn.panX, 0.001f)
        val zoomOut = InputPolicy.wheel(ctrl = true, shift = false, 0f, -1f, 30f)
        assertTrue(zoomOut.zoomFactor < 1f)
    }

    @Test
    fun fingerNavigatesByDefault() {
        assertEquals(
            InputAction.NAVIGATE,
            InputPolicy.action(PointerKind.FINGER, InputMode.FINGER_PAN_PENCIL_DRAW, 1),
        )
    }

    @Test
    fun fingerDrawsInFingerMode() {
        assertEquals(
            InputAction.DRAW,
            InputPolicy.action(PointerKind.FINGER, InputMode.FINGER_AND_PENCIL_DRAW, 1),
        )
    }

    @Test
    fun twoFingersAlwaysNavigate() {
        for (mode in InputMode.values()) {
            assertEquals(InputAction.NAVIGATE, InputPolicy.action(PointerKind.FINGER, mode, 2))
            assertEquals(InputAction.NAVIGATE, InputPolicy.action(PointerKind.FINGER, mode, 3))
            assertEquals(InputAction.NAVIGATE, InputPolicy.action(PointerKind.OTHER, mode, 2))
        }
    }

    @Test
    fun unknownPointerDoesNotDrawAlone() {
        for (mode in InputMode.values()) {
            assertEquals(InputAction.IGNORE, InputPolicy.action(PointerKind.OTHER, mode, 1))
        }
    }
}
