package org.rnote.android.ui

import android.view.KeyEvent

/** Actions reachable from a hardware keyboard, mirroring the desktop accelerators. */
enum class ShortcutAction {
    UNDO,
    REDO,
    SAVE,
    OPEN,
    NEW_TAB,
    CLOSE_TAB,
    COPY,
    CUT,
    PASTE,
    BOLD,
    ITALIC,
    PEN,
    SHAPER,
    TEXT,
    ERASER,
    SELECT,
    HAND,
    ZOOM_IN,
    ZOOM_OUT,
    ZOOM_RESET,
    DELETE_SELECTION,
    ESCAPE,
    SELECT_ALL,
    DUPLICATE_SELECTION,
    TOGGLE_SNAP,
    TOGGLE_OVERVIEW,
    TOGGLE_FOCUS,
    CLEAR_DOCUMENT,
    SHOW_SHORTCUTS,
    OPEN_CANVAS_MENU,
    OPEN_APP_MENU,
    NEXT_TAB,
    PREVIOUS_TAB,
    NUDGE_LEFT,
    NUDGE_RIGHT,
    NUDGE_UP,
    NUDGE_DOWN,
    COLOR_1,
    COLOR_2,
    COLOR_3,
    COLOR_4,
    COLOR_5,
    COLOR_6,
    COLOR_7,
    COLOR_8,
    COLOR_9,
}

/**
 * Maps a key with modifiers to an action. Separated from Compose so JVM tests
 * cover the table.
 */
object Shortcuts {
    fun action(keyCode: Int, ctrl: Boolean, shift: Boolean): ShortcutAction? {
        if (ctrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_Z -> if (shift) ShortcutAction.REDO else ShortcutAction.UNDO
                KeyEvent.KEYCODE_S -> ShortcutAction.SAVE
                KeyEvent.KEYCODE_T -> ShortcutAction.NEW_TAB
                KeyEvent.KEYCODE_W -> ShortcutAction.CLOSE_TAB
                KeyEvent.KEYCODE_C -> ShortcutAction.COPY
                KeyEvent.KEYCODE_X -> ShortcutAction.CUT
                KeyEvent.KEYCODE_V -> ShortcutAction.PASTE
                KeyEvent.KEYCODE_B -> ShortcutAction.BOLD
                KeyEvent.KEYCODE_I -> ShortcutAction.ITALIC
                KeyEvent.KEYCODE_1 -> ShortcutAction.PEN
                KeyEvent.KEYCODE_2 -> ShortcutAction.SHAPER
                KeyEvent.KEYCODE_3 -> ShortcutAction.TEXT
                KeyEvent.KEYCODE_4 -> ShortcutAction.ERASER
                KeyEvent.KEYCODE_5 -> ShortcutAction.SELECT
                KeyEvent.KEYCODE_6 -> ShortcutAction.HAND
                KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> ShortcutAction.ZOOM_IN
                KeyEvent.KEYCODE_MINUS -> ShortcutAction.ZOOM_OUT
                KeyEvent.KEYCODE_0 -> ShortcutAction.ZOOM_RESET
                KeyEvent.KEYCODE_A -> ShortcutAction.SELECT_ALL
                KeyEvent.KEYCODE_D -> ShortcutAction.DUPLICATE_SELECTION
                KeyEvent.KEYCODE_L -> ShortcutAction.CLEAR_DOCUMENT
                KeyEvent.KEYCODE_TAB -> if (shift) {
                    ShortcutAction.PREVIOUS_TAB
                } else {
                    ShortcutAction.NEXT_TAB
                }
                KeyEvent.KEYCODE_P -> if (shift) ShortcutAction.TOGGLE_SNAP else null
                KeyEvent.KEYCODE_O -> if (shift) ShortcutAction.TOGGLE_OVERVIEW else ShortcutAction.OPEN
                KeyEvent.KEYCODE_SLASH -> if (shift) ShortcutAction.SHOW_SHORTCUTS else null
                else -> null
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> ShortcutAction.DELETE_SELECTION
            KeyEvent.KEYCODE_ESCAPE -> ShortcutAction.ESCAPE
            KeyEvent.KEYCODE_F9 -> ShortcutAction.OPEN_CANVAS_MENU
            KeyEvent.KEYCODE_F10 -> ShortcutAction.OPEN_APP_MENU
            KeyEvent.KEYCODE_F11 -> ShortcutAction.TOGGLE_FOCUS
            KeyEvent.KEYCODE_DPAD_LEFT -> ShortcutAction.NUDGE_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> ShortcutAction.NUDGE_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> ShortcutAction.NUDGE_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> ShortcutAction.NUDGE_DOWN
            KeyEvent.KEYCODE_1 -> ShortcutAction.COLOR_1
            KeyEvent.KEYCODE_2 -> ShortcutAction.COLOR_2
            KeyEvent.KEYCODE_3 -> ShortcutAction.COLOR_3
            KeyEvent.KEYCODE_4 -> ShortcutAction.COLOR_4
            KeyEvent.KEYCODE_5 -> ShortcutAction.COLOR_5
            KeyEvent.KEYCODE_6 -> ShortcutAction.COLOR_6
            KeyEvent.KEYCODE_7 -> ShortcutAction.COLOR_7
            KeyEvent.KEYCODE_8 -> ShortcutAction.COLOR_8
            KeyEvent.KEYCODE_9 -> ShortcutAction.COLOR_9
            else -> null
        }
    }
}
