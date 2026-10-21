package org.rnote.android.canvas

import org.rnote.android.editor.InputMode

enum class PointerKind { FINGER, STYLUS, MOUSE, OTHER }

enum class PointerButton { NONE, PRIMARY, SECONDARY, TERTIARY }

enum class InputAction { DRAW, NAVIGATE, IGNORE }

/** Result of a mouse wheel event: a zoom factor and a pan delta in pixels. */
data class WheelAction(val zoomFactor: Float, val panX: Float, val panY: Float)

/**
 * Classifies a pointer for the current input mode. A stylus and a mouse always
 * draw. A finger draws only in [InputMode.FINGER_AND_PENCIL_DRAW]; otherwise it
 * navigates, and two or more pointers always navigate.
 *
 * The caller checks the tool: only pen, marker and eraser act on DRAW.
 */
object InputPolicy {
    /**
     * Like [action] but additionally understands mouse buttons and the
     * space-to-pan modifier from the desktop: the middle mouse button and
     * space always navigate, the primary mouse button draws.
     */
    fun gestureAction(
        kind: PointerKind,
        mode: InputMode,
        pointerCount: Int,
        button: PointerButton,
        spacePressed: Boolean,
    ): InputAction {
        if (spacePressed) return InputAction.NAVIGATE
        if (kind == PointerKind.MOUSE) {
            return when (button) {
                PointerButton.TERTIARY -> InputAction.NAVIGATE
                PointerButton.SECONDARY -> InputAction.IGNORE
                else -> InputAction.DRAW
            }
        }
        return action(kind, mode, pointerCount)
    }

    /** Desktop wheel rules: wheel pans, Shift pans sideways, Ctrl zooms. */
    fun wheel(
        ctrl: Boolean,
        shift: Boolean,
        horizontal: Float,
        vertical: Float,
        step: Float,
    ): WheelAction {
        var h = horizontal
        var v = vertical
        if (shift) {
            h += v
            v = 0f
        }
        if (ctrl) {
            if (v == 0f) v = h
            val factor = when {
                v > 0f -> 1.15f
                v < 0f -> 1f / 1.15f
                else -> 1f
            }
            return WheelAction(factor, 0f, 0f)
        }
        return WheelAction(1f, h * step, -v * step)
    }

    fun action(kind: PointerKind, mode: InputMode, pointerCount: Int): InputAction = when (kind) {
        PointerKind.STYLUS, PointerKind.MOUSE -> InputAction.DRAW
        PointerKind.FINGER -> when {
            pointerCount >= 2 -> InputAction.NAVIGATE
            mode == InputMode.FINGER_AND_PENCIL_DRAW -> InputAction.DRAW
            else -> InputAction.NAVIGATE
        }
        PointerKind.OTHER -> if (pointerCount >= 2) InputAction.NAVIGATE else InputAction.IGNORE
    }
}
