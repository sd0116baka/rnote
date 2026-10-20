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
    fun plainKeysHandleSelectionAndEscape() {
        assertEquals(
            ShortcutAction.DELETE_SELECTION,
            Shortcuts.action(KeyEvent.KEYCODE_DEL, false, false),
        )
        assertEquals(
            ShortcutAction.DELETE_SELECTION,
            Shortcuts.action(KeyEvent.KEYCODE_FORWARD_DEL, false, false),
        )
        assertEquals(ShortcutAction.ESCAPE, Shortcuts.action(KeyEvent.KEYCODE_ESCAPE, false, false))
        assertNull(Shortcuts.action(KeyEvent.KEYCODE_A, false, false))
        assertNull(Shortcuts.action(KeyEvent.KEYCODE_A, true, false))
    }
}
