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
                KeyEvent.KEYCODE_O -> ShortcutAction.OPEN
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
                else -> null
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> ShortcutAction.DELETE_SELECTION
            KeyEvent.KEYCODE_ESCAPE -> ShortcutAction.ESCAPE
            else -> null
        }
    }
}
