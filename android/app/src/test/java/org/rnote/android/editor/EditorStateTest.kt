package org.rnote.android.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rnote.android.model.InkPoint
import org.rnote.android.model.NoteDocument
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EditorStateTest {
    private fun points(vararg coordinates: Pair<Float, Float>): List<InkPoint> =
        coordinates.map { (x, y) -> InkPoint(x, y, 0.5f, 0.0) }

    @Test
    fun defaultInputModeMatchesIpad() {
        val state = EditorState()
        assertEquals(InputMode.FINGER_PAN_PENCIL_DRAW, state.inputMode)
        assertEquals(Tool.PEN, state.tool)
        assertEquals(0, state.document.elements.size)
    }

    @Test
    fun strokeCommitIsUndoableThroughTheSharedEntry() {
        val state = EditorState()
        state.addStroke(points(0f to 0f, 10f to 10f, 20f to 4f))
        assertEquals(1, state.document.elements.size)
        assertTrue(state.canUndo)

        assertTrue(state.undo())
        assertEquals(0, state.document.elements.size)
        assertTrue(state.canRedo)

        assertTrue(state.redo())
        assertEquals(1, state.document.elements.size)
    }

    @Test
    fun eraserRemovesOnlyStrokesUnderThePointerAndUsesOneCheckpoint() {
        val state = EditorState()
        state.addStroke(points(0f to 0f, 100f to 0f))
        state.addStroke(points(0f to 40f, 100f to 40f))
        state.addStroke(points(0f to 200f, 100f to 200f))
        assertEquals(3, state.document.elements.size)

        state.beginEraseGesture()
        assertTrue(state.eraseAt(50f, 0f, 3f))
        assertTrue(state.eraseAt(50f, 40f, 3f))
        assertFalse(state.eraseAt(500f, 500f, 6f))
        state.endEraseGesture()
        assertEquals(1, state.document.elements.size)

        // One undo restores the single gesture, not one sample.
        assertTrue(state.undo())
        assertEquals(3, state.document.elements.size)
    }

    @Test
    fun saveAndOpenStreamsRoundTripTitleAndContent() {
        val state = EditorState()
        state.setTitle("Stream note")
        state.addStroke(points(1f to 2f, 30f to 40f))
        val buffer = ByteArrayOutputStream()
        state.save(buffer)
        assertFalse(state.document.dirty)

        val reopened = EditorState()
        reopened.open(ByteArrayInputStream(buffer.toByteArray()), "Stream note.rnote")
        assertEquals(1, reopened.document.elements.size)
        assertEquals("Stream note", reopened.document.title)
    }

    @Test
    fun toolChangesDoNotTouchDocumentHistory() {
        val state = EditorState()
        state.addStroke(points(0f to 0f, 5f to 5f))
        val revision = state.document.revision
        state.setTool(Tool.ERASER)
        state.setTool(Tool.PEN)
        state.setInkWidth(16f)
        state.setInkColor(0xFF00FF00.toInt())
        assertEquals(revision, state.document.revision)
        assertEquals(1, state.document.elements.size)
        assertTrue(state.undo())
        assertEquals(0, state.document.elements.size)
    }

    @Test
    fun newDocumentClearsDocumentAndHistory() {
        val state = EditorState()
        state.addStroke(points(0f to 0f, 5f to 5f))
        state.newDocument("Untitled 2")
        assertEquals(0, state.document.elements.size)
        assertFalse(state.canUndo)
        assertEquals("Untitled 2", state.document.title)
        val reread = NoteDocument()
        reread.decode(state.document.encode())
        assertEquals(0, reread.elements.size)
        assertEquals("Untitled 2", reread.title)
    }
}
