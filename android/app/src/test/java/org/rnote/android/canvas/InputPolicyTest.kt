package org.rnote.android.canvas

import org.junit.Assert.assertEquals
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
