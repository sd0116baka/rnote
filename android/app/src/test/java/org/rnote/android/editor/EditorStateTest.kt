package org.rnote.android.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.model.Element
import org.rnote.android.model.InkPoint
import org.rnote.android.model.NoteDocument
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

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
    fun recoveryCopyRestoresUnsavedWorkAndStaysDirty() {
        val directory = createTempDir()
        try {
            val file = File(directory, EditorState.AUTOSAVE_FILE_NAME)
            val state = EditorState()
            state.addStroke(points(0f to 0f, 100f to 0f))
            assertTrue(state.document.dirty)

            state.writeRecovery(file)
            assertTrue(file.isFile)
            assertTrue("Writing a recovery copy must not save the document", state.document.dirty)

            val restored = EditorState()
            restored.restoreRecovery(file)
            assertEquals(1, restored.document.elements.size)
            assertTrue("Recovered work is unsaved", restored.document.dirty)
            assertFalse(restored.canUndo)

            restored.discardRecovery()
            assertFalse("A discard must remove the recovery copy", file.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun savingOrReplacingTheDocumentDropsTheRecoveryCopy() {
        val directory = createTempDir()
        try {
            val file = File(directory, EditorState.AUTOSAVE_FILE_NAME)
            val state = EditorState()
            state.addStroke(points(0f to 0f, 100f to 0f))
            state.writeRecovery(file)
            assertTrue(file.isFile)

            val target = File(directory, "saved.rnote")
            state.saveTo(target)
            assertFalse("A save must drop the recovery copy", file.exists())
            assertFalse(state.document.dirty)

            state.addStroke(points(0f to 10f, 100f to 10f))
            state.writeRecovery(file)
            state.newDocument()
            assertFalse("A new document must drop the recovery copy", file.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun viewStateIsRememberedAndResetForANewDocument() {
        val state = EditorState()
        state.recordCamera(12f, -8f, 2.5f)
        assertEquals(12f, state.viewOffsetX, 0.001f)
        assertEquals(-8f, state.viewOffsetY, 0.001f)
        assertEquals(2.5f, state.viewZoom, 0.001f)

        state.newDocument()
        assertEquals(0f, state.viewOffsetX, 0.001f)
        assertEquals(0f, state.viewOffsetY, 0.001f)
        assertEquals(1f, state.viewZoom, 0.001f)
    }

    private fun rectShape(): JSONObject = JSONObject().put(
        "shapestroke",
        JSONObject()
            .put(
                "shape",
                JSONObject().put(
                    "rect",
                    JSONObject()
                        .put("cuboid", JSONObject().put("half_extents", JSONArray().put(50).put(30)))
                        .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(100).put(100)),
                ),
            )
            .put("style", JSONObject().put("smooth", JSONObject().put("stroke_width", 3))),
    )

    @Test
    fun textStrokesAreCreatedAndEditedAsUndoSteps() {
        val state = EditorState()
        state.setInkColor(0xFF204080.toInt())
        val element = state.addText("Hello", 100f, 200f, 40f)!!
        assertEquals(1, state.document.elements.size)
        assertEquals("Hello", element.text)
        assertEquals(40f, element.textFontSize, 0.001f)
        assertEquals("Text is selected after creation", 1, state.selectionCount)
        assertTrue(element.supported)

        assertTrue(state.undo())
        assertEquals(0, state.document.elements.size)

        state.redo()
        val restored = state.document.elements.single()
        assertTrue(state.updateText(restored, "Hello world"))
        assertEquals("Hello world", state.document.elements.single().text)
        assertTrue(state.undo())
        assertEquals("Hello", state.document.elements.single().text)
    }

    @Test
    fun textStyleIsStoredInTheCreatedStroke() {
        val state = EditorState()
        state.setTextBold(true)
        state.setTextItalic(true)
        state.setTextAlignment("center")
        val element = state.addText("Hi", 0f, 0f, 24f)!!
        assertTrue(element.textBold)
        assertTrue(element.textItalic)
        assertEquals("center", element.textAlignment)
        assertEquals(24f, element.textFontSize, 0.001f)
    }

    @Test
    fun selectionDeleteAndCopyUseTheSelection() {
        val state = EditorState()
        state.addStroke(points(0f to 0f, 100f to 0f))
        state.addStroke(points(0f to 200f, 100f to 200f))
        val first = state.document.elements.first()
        state.setSelection(listOf(first))
        assertEquals(1, state.selectionCount)

        assertTrue(state.copySelection())
        assertEquals(1, state.clipboardCount)

        assertTrue(state.deleteSelection())
        assertEquals(1, state.document.elements.size)
        assertEquals(0, state.selectionCount)
        assertTrue(state.undo())
        assertEquals(2, state.document.elements.size)
        assertEquals("History changes clear the selection", 0, state.selectionCount)
    }

    @Test
    fun documentConfigChangesSurviveASave() {
        val state = EditorState()
        state.setLayout("fixed_size")
        state.setBackgroundPattern("grid")
        state.setBackgroundColor(0xFFFDF6E3.toInt())
        state.setShowBorders(false)
        state.setPageFormat(595f, 842f, 96f)

        assertEquals("fixed_size", state.layout)
        assertEquals("grid", state.backgroundPattern)
        assertFalse(state.showBorders)
        assertEquals(595.0, state.document.config.getJSONObject("format").getDouble("width"), 0.001)

        val reopened = NoteDocument()
        reopened.decode(state.document.encode())
        assertEquals("fixed_size", reopened.config.getString("layout"))
        assertEquals("grid", reopened.config.getJSONObject("background").getString("pattern"))
        assertFalse(reopened.config.getJSONObject("format").getBoolean("show_borders"))
        assertEquals(842.0, reopened.config.getJSONObject("format").getDouble("height"), 0.001)
    }

    @Test
    fun isometricPatternsAreAccepted() {
        val state = EditorState()
        for (pattern in listOf("isometric_grid", "isometric_dots")) {
            state.setBackgroundPattern(pattern)
            assertEquals(pattern, state.backgroundPattern)
        }
    }

    @Test
    fun unknownLayoutOrPatternIsRejected() {
        val state = EditorState()
        org.junit.Assert.assertThrows(org.rnote.android.model.RnoteError::class.java) {
            state.setLayout("endless")
        }
        org.junit.Assert.assertThrows(org.rnote.android.model.RnoteError::class.java) {
            state.setBackgroundPattern("spiral")
        }
    }

    @Test
    fun shapeStrokesCommitAsOneUndoStep() {
        val state = EditorState()
        state.setShapeKind("rect")
        assertEquals(2, state.addShapeStrokes(listOf(rectShape(), rectShape())))
        assertEquals(2, state.document.elements.size)
        assertTrue(state.document.elements.all { it.supported })

        assertTrue(state.undo())
        assertEquals("One undo removes the whole construction", 0, state.document.elements.size)
    }

    @Test
    fun shapeStyleCarriesWidthColourAndFill() {
        val state = EditorState()
        state.setInkWidth(8f)
        state.setInkColor(0xFF204080.toInt())

        val plain = state.shapeStyleJson().getJSONObject("smooth")
        assertEquals(8.0, plain.getDouble("stroke_width"), 0.001)
        assertEquals(0x20 / 255.0, plain.getJSONObject("stroke_color").getDouble("r"), 0.01)
        assertTrue("Fill stays empty until it is enabled", plain.isNull("fill_color"))
        assertEquals("const", plain.getString("pressure_curve"))

        state.setShapeFill(true)
        state.setFillColor(0x55123456)
        val filled = state.shapeStyleJson().getJSONObject("smooth")
            .getJSONObject("fill_color")
        assertEquals(0x12 / 255.0, filled.getDouble("r"), 0.01)
        assertEquals(0x55 / 255.0, filled.getDouble("a"), 0.01)
    }

    @Test
    fun unknownShapeKindIsRejected() {
        val state = EditorState()
        org.junit.Assert.assertThrows(org.rnote.android.model.RnoteError::class.java) {
            state.setShapeKind("blob")
        }
    }

    @Test
    fun splitEraserKeepsTheRemainingPartsAndUsesOneCheckpoint() {
        val state = EditorState()
        state.setEraserStyle(EraserStyle.SPLIT_COLLIDING_STROKES)
        state.addStroke(points(0f to 0f, 25f to 0f, 50f to 0f, 75f to 0f, 100f to 0f, 125f to 0f))
        assertEquals(1, state.document.elements.size)

        state.beginEraseGesture()
        assertTrue(state.eraseAt(50f, 0f, state.eraserTolerance()))
        state.endEraseGesture()

        assertEquals("The covered part must split the stroke", 2, state.document.elements.size)
        val bounds = state.document.elements.map { it.bounds }.sortedBy { it.minX }
        assertEquals("Nothing stays inside the covered part", 25f, bounds[0].maxX, 1f)
        assertEquals(75f, bounds[1].minX, 1f)
        assertTrue("Split strokes stay editable", state.document.elements.all { it.supported })

        // One undo restores the single stroke, not one piece.
        assertTrue(state.undo())
        assertEquals(1, state.document.elements.size)
    }

    @Test
    fun splitEraserStillTrashesShapesAndKeepsPreservedObjects() {
        val state = EditorState()
        state.setEraserStyle(EraserStyle.SPLIT_COLLIDING_STROKES)
        val shape = JSONObject().put(
            "shapestroke",
            JSONObject()
                .put(
                    "shape",
                    JSONObject().put(
                        "rect",
                        JSONObject()
                            .put("cuboid", JSONObject().put("half_extents", JSONArray().put(50).put(30)))
                            .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(200).put(200)),
                    ),
                )
                .put("style", JSONObject().put("smooth", JSONObject().put("stroke_width", 3))),
        )
        state.document.add(Element(shape))
        state.document.add(
            Element(
                JSONObject().put(
                    "textstroke",
                    JSONObject().put("text", "preserved")
                        .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(400).put(400)),
                ),
            ),
        )
        assertEquals(2, state.document.elements.size)

        state.beginEraseGesture()
        assertTrue("A shape is trashed in split mode too", state.eraseAt(200f, 200f, 6f))
        assertFalse("Preserved objects are never erased", state.eraseAt(450f, 420f, 6f))
        state.endEraseGesture()

        assertEquals(1, state.document.elements.size)
        assertEquals("textstroke", state.document.elements[0].kind)
    }

    @Test
    fun eraserWidthIsClampedAndDrivesTheTolerance() {
        val state = EditorState()
        assertEquals(EditorState.ERASER_WIDTH_DEFAULT, state.eraserWidth, 0.001f)
        assertEquals(EditorState.ERASER_WIDTH_DEFAULT / 2f, state.eraserTolerance(), 0.001f)

        state.setEraserWidth(0f)
        assertEquals(EditorState.ERASER_WIDTH_MIN, state.eraserWidth, 0.001f)
        state.setEraserWidth(1000f)
        assertEquals(EditorState.ERASER_WIDTH_MAX, state.eraserWidth, 0.001f)
    }

    @Test
    fun selectionCanBeSelectedDuplicatedAndNudged() {
        val state = EditorState()
        state.addStroke(points(100f to 100f, 300f to 100f))
        state.addStroke(points(100f to 200f, 300f to 200f))
        assertEquals(2, state.selectAll())
        assertEquals(2, state.duplicateSelection())
        assertEquals(4, state.document.elements.size)
        assertEquals(2, state.selectionCount)

        state.deleteSelection()
        assertEquals(2, state.document.elements.size)
    }

    @Test
    fun snapPositionsFollowsThePatternAndDocumentGrids() {
        val state = EditorState()
        state.setBackgroundPattern("dots")
        state.setPatternSize(10f, 10f)
        state.setLayout("infinite")
        val snapped = state.snapPosition(13f, 17f)
        assertEquals(10f, snapped[0], 0.001f)
        assertEquals(20f, snapped[1], 0.001f)

        state.setBackgroundPattern("lines")
        val line = state.snapPosition(13f, 17f)
        assertEquals(13f, line[0], 0.001f)
        assertEquals(20f, line[1], 0.001f)

        state.setBackgroundPattern("grid")
        state.setLayout("fixed_size")
        state.setPageFormat(100f, 200f)
        // Close to the page edge: snap to the document grid instead.
        val edge = state.snapPosition(94f, 40f)
        assertEquals(100f, edge[0], 0.001f)
        assertEquals(40f, edge[1], 0.001f)
    }

    @Test
    fun snapPositionsLeavesIsometricPointsOnTheLattice() {
        val state = EditorState()
        state.setBackgroundPattern("isometric_grid")
        state.setPatternSize(20f, 20f)
        val snapped = state.snapPosition(9f, 4f)
        val columnWidth = 20f * 1.7320508f
        val q = snapped[0] / columnWidth + snapped[1] / 20f
        val r = snapped[0] / columnWidth - snapped[1] / 20f
        assertEquals("q must be a lattice integer", q, kotlin.math.round(q), 0.001f)
        assertEquals("r must be a lattice integer", r, kotlin.math.round(r), 0.001f)
    }

    @Test
    fun eraserIgnoresTextAndPreservedObjects() {
        val state = EditorState()
        val text = state.textStroke("preserved", 100f, 40f)
        state.document.add(Element(text))
        val unknown = JSONObject().put(
            "futureobject",
            JSONObject().put(
                "rectangle",
                JSONObject()
                    .put("cuboid", JSONObject().put("half_extents", JSONArray().put(50).put(30)))
                    .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(300).put(200)),
            ),
        )
        state.document.add(Element(unknown))
        state.document.add(NoteDocument.brush(points(0f to 0f, 100f to 0f), 0xFF000000.toInt(), 4f))
        assertEquals(3, state.document.elements.size)
        assertTrue(state.document.elements[0].supported)
        assertFalse(state.document.elements[1].supported)

        state.beginEraseGesture()
        // The desktop eraser ignores text strokes and preserved objects.
        assertFalse(state.eraseAt(100f, 40f, 4f))
        assertFalse(state.eraseAt(300f, 200f, 4f))
        assertEquals(3, state.document.elements.size)
        assertTrue(state.eraseAt(50f, 0f, 4f))
        state.endEraseGesture()
        assertEquals(2, state.document.elements.size)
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
