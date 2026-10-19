package org.rnote.android.canvas

import org.rnote.android.editor.InputMode

enum class PointerKind { FINGER, STYLUS, MOUSE, OTHER }

enum class InputAction { DRAW, NAVIGATE, IGNORE }

/**
 * Classifies a pointer for the current input mode. A stylus and a mouse always
 * draw. A finger draws only in [InputMode.FINGER_AND_PENCIL_DRAW]; otherwise it
 * navigates, and two or more pointers always navigate.
 *
 * The caller checks the tool: only pen, marker and eraser act on DRAW.
 */
object InputPolicy {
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
