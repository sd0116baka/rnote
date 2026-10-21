package org.rnote.android.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutsTest {
    @Test
    fun undoSaveAndTabsMatchTheDesktopAccelerators() {
        assertEquals(ShortcutAction.UNDO, Shortcuts.action(KeyEvent.KEYCODE_Z, true, false))
        assertEquals(ShortcutAction.REDO, Shortcuts.action(KeyEvent.KEYCODE_Z, true, true))
        assertEquals(ShortcutAction.SAVE, Shortcuts.action(KeyEvent.KEYCODE_S, true, false))
        assertEquals(ShortcutAction.OPEN, Shortcuts.action(KeyEvent.KEYCODE_O, true, false))
        assertEquals(ShortcutAction.NEW_TAB, Shortcuts.action(KeyEvent.KEYCODE_T, true, false))
        assertEquals(ShortcutAction.CLOSE_TAB, Shortcuts.action(KeyEvent.KEYCODE_W, true, false))
    }

    @Test
    fun penStylesMatchCtrlOneToSix() {
        assertEquals(ShortcutAction.PEN, Shortcuts.action(KeyEvent.KEYCODE_1, true, false))
        assertEquals(ShortcutAction.SHAPER, Shortcuts.action(KeyEvent.KEYCODE_2, true, false))
        assertEquals(ShortcutAction.TEXT, Shortcuts.action(KeyEvent.KEYCODE_3, true, false))
        assertEquals(ShortcutAction.ERASER, Shortcuts.action(KeyEvent.KEYCODE_4, true, false))
        assertEquals(ShortcutAction.SELECT, Shortcuts.action(KeyEvent.KEYCODE_5, true, false))
        assertEquals(ShortcutAction.HAND, Shortcuts.action(KeyEvent.KEYCODE_6, true, false))
    }

    @Test
    fun clipboardAndZoomAndTextStyles() {
        assertEquals(ShortcutAction.COPY, Shortcuts.action(KeyEvent.KEYCODE_C, true, false))
        assertEquals(ShortcutAction.CUT, Shortcuts.action(KeyEvent.KEYCODE_X, true, false))
        assertEquals(ShortcutAction.PASTE, Shortcuts.action(KeyEvent.KEYCODE_V, true, false))
        assertEquals(ShortcutAction.BOLD, Shortcuts.action(KeyEvent.KEYCODE_B, true, false))
        assertEquals(ShortcutAction.ITALIC, Shortcuts.action(KeyEvent.KEYCODE_I, true, false))
        assertEquals(ShortcutAction.ZOOM_IN, Shortcuts.action(KeyEvent.KEYCODE_EQUALS, true, false))
        assertEquals(ShortcutAction.ZOOM_OUT, Shortcuts.action(KeyEvent.KEYCODE_MINUS, true, false))
        assertEquals(ShortcutAction.ZOOM_RESET, Shortcuts.action(KeyEvent.KEYCODE_0, true, false))
    }

    @Test
    fun desktopSelectionAndMenuAccelerators() {
        assertEquals(ShortcutAction.SELECT_ALL, Shortcuts.action(KeyEvent.KEYCODE_A, true, false))
        assertEquals(
            ShortcutAction.DUPLICATE_SELECTION,
            Shortcuts.action(KeyEvent.KEYCODE_D, true, false),
        )
        assertEquals(
            ShortcutAction.TOGGLE_SNAP,
            Shortcuts.action(KeyEvent.KEYCODE_P, true, true),
        )
        assertEquals(
            ShortcutAction.TOGGLE_OVERVIEW,
            Shortcuts.action(KeyEvent.KEYCODE_O, true, true),
        )
        assertEquals(
            ShortcutAction.OPEN,
            Shortcuts.action(KeyEvent.KEYCODE_O, true, false),
        )
        assertEquals(
            ShortcutAction.CLEAR_DOCUMENT,
            Shortcuts.action(KeyEvent.KEYCODE_L, true, false),
        )
        assertEquals(
            ShortcutAction.NEXT_TAB,
            Shortcuts.action(KeyEvent.KEYCODE_TAB, true, false),
        )
        assertEquals(
            ShortcutAction.PREVIOUS_TAB,
            Shortcuts.action(KeyEvent.KEYCODE_TAB, true, true),
        )
        assertEquals(
            ShortcutAction.SHOW_SHORTCUTS,
            Shortcuts.action(KeyEvent.KEYCODE_SLASH, true, true),
        )
        assertNull(Shortcuts.action(KeyEvent.KEYCODE_TAB, false, false))
    }

    @Test
    fun functionKeysOpenMenusAndFocusMode() {
        assertEquals(
            ShortcutAction.OPEN_CANVAS_MENU,
            Shortcuts.action(KeyEvent.KEYCODE_F9, false, false),
        )
        assertEquals(
            ShortcutAction.OPEN_APP_MENU,
            Shortcuts.action(KeyEvent.KEYCODE_F10, false, false),
        )
        assertEquals(
            ShortcutAction.TOGGLE_FOCUS,
            Shortcuts.action(KeyEvent.KEYCODE_F11, false, false),
        )
    }

    @Test
    fun plainKeysHandleSelectionEscapeAndPalette() {
        assertEquals(
            ShortcutAction.DELETE_SELECTION,
            Shortcuts.action(KeyEvent.KEYCODE_DEL, false, false),
        )
        assertEquals(
            ShortcutAction.DELETE_SELECTION,
            Shortcuts.action(KeyEvent.KEYCODE_FORWARD_DEL, false, false),
        )
        assertEquals(ShortcutAction.ESCAPE, Shortcuts.action(KeyEvent.KEYCODE_ESCAPE, false, false))
        assertEquals(ShortcutAction.COLOR_1, Shortcuts.action(KeyEvent.KEYCODE_1, false, false))
        assertEquals(ShortcutAction.COLOR_9, Shortcuts.action(KeyEvent.KEYCODE_9, false, false))
        assertEquals(ShortcutAction.PEN, Shortcuts.action(KeyEvent.KEYCODE_1, true, false))
        assertNull(Shortcuts.action(KeyEvent.KEYCODE_A, false, false))
    }

    @Test
    fun arrowKeysNudgeTheSelection() {
        assertEquals(ShortcutAction.NUDGE_LEFT, Shortcuts.action(KeyEvent.KEYCODE_DPAD_LEFT, false, false))
        assertEquals(ShortcutAction.NUDGE_RIGHT, Shortcuts.action(KeyEvent.KEYCODE_DPAD_RIGHT, false, false))
        assertEquals(ShortcutAction.NUDGE_UP, Shortcuts.action(KeyEvent.KEYCODE_DPAD_UP, false, false))
        assertEquals(ShortcutAction.NUDGE_DOWN, Shortcuts.action(KeyEvent.KEYCODE_DPAD_DOWN, false, false))
    }
}
