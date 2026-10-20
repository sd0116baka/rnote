package org.rnote.android.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A single `.rnote` document (format 0.15 save, 0.5-0.15 read).
 *
 * The model keeps the upstream stroke store order and unknown metadata. Every
 * edit starts with [checkpoint]; undo and redo restore whole element lists, so
 * gestures that only change the canvas camera never touch this history.
 */
class NoteDocument {
    var snapshot: JSONObject = defaultSnapshot()
        private set
    private val elementList = mutableListOf<Element>()
    val elements: List<Element> get() = elementList

    var title: String = "Untitled"
    var file: File? = null
    var dirty: Boolean = false
        private set
    var revision: Long = 0
        private set
    var onChanged: (() -> Unit)? = null

    private class HistoryState(val metadata: JSONObject, val elements: List<Element>)

    /**
     * The engine snapshot exactly as read from the file. Saving starts from it,
     * so untouched fields keep their original numbers.
     */
    private var sourceSnapshot: JsonObject? = null

    private val undoStates = ArrayDeque<HistoryState>()
    private val redoStates = ArrayDeque<HistoryState>()

    val canUndo: Boolean get() = undoStates.isNotEmpty()
    val canRedo: Boolean get() = redoStates.isNotEmpty()

    fun checkpoint() {
        undoStates.addLast(historySnapshot())
        // The upstream editor retains 100 history states including the live state.
        while (undoStates.size > 99) undoStates.removeFirst()
        redoStates.clear()
    }

    private fun historySnapshot() = HistoryState(JSONObject(snapshot.toString()), elementList.toList())

    fun add(element: Element) {
        checkpoint()
        elementList.add(element)
        notifyChanged()
    }

    /** Replaces elements in place and returns the replacements. No checkpoint. */
    fun replaceAll(replacements: Map<Element, Element>): List<Element> {
        if (replacements.isEmpty()) return emptyList()
        val replaced = mutableListOf<Element>()
        for (index in elementList.indices) {
            val next = replacements[elementList[index]] ?: continue
            elementList[index] = next
            replaced.add(next)
        }
        if (replaced.isNotEmpty()) notifyChanged()
        return replaced
    }

    /** Appends elements without a checkpoint, for example shape strokes. */
    fun appendAll(elements: Collection<Element>) {
        if (elements.isEmpty()) return
        elementList.addAll(elements)
        notifyChanged()
    }

    fun removeAll(removed: Collection<Element>, checkpoint: Boolean = true) {
        if (removed.isEmpty()) return
        if (checkpoint) checkpoint()
        elementList.removeAll(removed.toSet())
        notifyChanged()
    }

    /**
     * Applies one eraser step: [leading] replaces elements in place, [removed]
     * elements disappear and [additions] are appended. It takes no checkpoint;
     * the caller owns the single checkpoint for the whole gesture.
     */
    fun applyErase(
        leading: Map<Element, Element>,
        removed: Collection<Element>,
        additions: Collection<Element>,
    ) {
        if (leading.isEmpty() && removed.isEmpty() && additions.isEmpty()) return
        val removedSet = removed.toHashSet()
        val next = ArrayList<Element>(elementList.size + additions.size)
        for (element in elementList) {
            val replacement = leading[element]
            when {
                replacement != null -> next.add(replacement)
                element in removedSet -> Unit
                else -> next.add(element)
            }
        }
        next.addAll(additions)
        elementList.clear()
        elementList.addAll(next)
        notifyChanged()
    }

    fun undo(): Boolean {
        val state = undoStates.removeLastOrNull() ?: return false
        redoStates.addLast(historySnapshot())
        restore(state)
        return true
    }

    fun redo(): Boolean {
        val state = redoStates.removeLastOrNull() ?: return false
        undoStates.addLast(historySnapshot())
        restore(state)
        return true
    }

    private fun restore(state: HistoryState) {
        snapshot = JSONObject(state.metadata.toString())
        elementList.clear()
        elementList.addAll(state.elements)
        notifyChanged()
    }

    /** Mutates the document config in place, like the desktop document settings. */
    fun updateConfig(block: (JSONObject) -> Unit) {
        val document = snapshot.optJSONObject("document")
            ?: JSONObject().also { snapshot.put("document", it) }
        val config = document.optJSONObject("config")
            ?: JSONObject().also { document.put("config", it) }
        block(config)
        notifyChanged()
    }

    fun notifyChanged() {
        revision++
        dirty = true
        onChanged?.invoke()
    }

    fun orderedElements(): List<Element> = elementList.withIndex()
        .sortedWith(compareBy({ layerRank(it.value.layer) }, { it.index }))
        .map { it.value }

    /** True when the layout uses a fixed page instead of an endless canvas. */
    fun isBounded(): Boolean {
        val layout = config.optString("layout", "infinite")
        return layout == "fixed_size" || layout == "continuous_vertical"
    }

    /** Bounds used for the saved document rectangle, matching the iPad logic. */
    fun paperBounds(): Bounds {
        val layout = config.optString("layout", "infinite")
        val format = config.optJSONObject("format") ?: JSONObject()
        val width = maxOf(32.0, format.optDouble("width", 794.0)).toFloat()
        val height = maxOf(32.0, format.optDouble("height", 1123.0)).toFloat()
        if (layout == "fixed_size") return Bounds(0f, 0f, width, height)
        if (layout == "continuous_vertical") {
            var bottom = height
            for (element in elementList) bottom = maxOf(bottom, element.bounds.maxY)
            val pages = kotlin.math.ceil(bottom / height).toDouble()
            return Bounds(0f, 0f, width, maxOf(height.toDouble(), pages * height).toFloat())
        }
        var bounds = Bounds(0f, 0f, width, height)
        for (element in elementList) bounds = bounds.union(element.bounds)
        return bounds
    }

    val config: JSONObject
        get() = snapshot.optJSONObject("document")?.optJSONObject("config") ?: JSONObject()

    fun encode(): ByteArray {
        // Start from the original snapshot so untouched fields, including large
        // integers, are written back exactly.
        val store = sourceSnapshot?.deepCopy() ?: RawJson.parseObject(snapshot.toString())
        store.addProperty("android_title", title)
        store.addProperty("ipad_title", title)

        // The in-memory document node carries config changes, so it replaces the
        // node from the source snapshot.
        val document = RawJson.of(snapshot.optJSONObject("document") ?: JSONObject()).asJsonObject
        val bounds = paperBounds()
        document.addProperty("x", bounds.minX)
        document.addProperty("y", bounds.minY)
        document.addProperty("width", bounds.width)
        document.addProperty("height", bounds.height)
        store.add("document", document)

        val strokes = JsonArray().apply { add(emptySlot()) }
        val chrono = JsonArray().apply { add(emptySlot()) }
        elementList.forEachIndexed { index, element ->
            strokes.add(slot(element.source ?: RawJson.parseElement(element.raw.toString()), 1))
            val chronoValue = JsonObject().apply {
                addProperty("t", index + 1)
                add("layer", RawJson.of(element.layer))
            }
            chrono.add(slot(chronoValue, 1))
        }
        store.add("stroke_components", strokes)
        store.add("chrono_components", chrono)
        store.addProperty("chrono_counter", elementList.size + 1)

        val wrapper = JsonObject().apply {
            addProperty("version", RnoteFile.FORMAT_VERSION)
            add(
                "data",
                JsonObject().apply { add("engine_snapshot", store) },
            )
        }
        return RnoteFile.compress(wrapper.toString().toByteArray(Charsets.UTF_8))
    }

    private fun emptySlot(): JsonObject = JsonObject().apply {
        add("value", JsonNull.INSTANCE)
        addProperty("version", 0)
    }

    private fun slot(value: JsonElement, version: Int): JsonObject = JsonObject().apply {
        add("value", value)
        addProperty("version", version)
    }

    /**
     * Reads 0.5 through 0.15 files. Elements whose kind Android cannot draw yet
     * are kept with their original JSON and marked unsupported.
     */
    fun decode(bytes: ByteArray) {
        val text = String(RnoteFile.decompress(bytes), Charsets.UTF_8)
        val wrapper = JSONObject(text)
        val losslessStore = runCatching {
            val data = RawJson.parseObject(text).getAsJsonObject("data")
            when {
                data.has("engine_snapshot") -> data.getAsJsonObject("engine_snapshot")
                data.has("store_snapshot") -> {
                    val snapshot = data.getAsJsonObject("store_snapshot")
                    val document = data.get("document") ?: data.get("sheet")
                    if (document != null) snapshot.add("document", document)
                    snapshot
                }
                else -> null
            }
        }.getOrNull()
        val version = wrapper.optString("version", "")
        val parts = version.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size < 2 || parts[0] != 0 || parts[1] !in 5..15) {
            throw RnoteError("Supported Rnote versions: 0.5 through 0.15.")
        }
        val data = wrapper.optJSONObject("data")
            ?: throw RnoteError("This file does not contain a supported Rnote document.")
        val store = when {
            data.has("engine_snapshot") -> JSONObject(data.getJSONObject("engine_snapshot").toString())
            data.has("store_snapshot") -> {
                val snapshot = JSONObject(data.getJSONObject("store_snapshot").toString())
                snapshot.put(
                    "document",
                    data.optJSONObject("document") ?: data.optJSONObject("sheet") ?: JSONObject(),
                )
                snapshot
            }
            else -> throw RnoteError("The Rnote document has no stroke store.")
        }
        val strokes = store.optJSONArray("stroke_components")
            ?: throw RnoteError("The Rnote stroke store is invalid.")
        if (!store.has("camera")) {
            store.put("camera", JSONObject().put("offset", JSONArray().put(0).put(0))
                .put("size", JSONArray().put(1000).put(800)).put("zoom", 1))
        }
        if (parts[1] < 13) upgradeDocumentConfig(store)

        val chronology = store.optJSONArray("chrono_components") ?: JSONArray()
        // Values from the lossless tree keep every number exact. Older files
        // are upgraded on that tree, so 64 bit values survive the rewrite.
        val losslessComponents = losslessStore
            ?.get("stroke_components")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
        val indexed = mutableListOf<Pair<Int, Element>>()
        for (index in 0 until strokes.length()) {
            val entry = strokes.optJSONObject(index) ?: continue
            val raw = entry.optJSONObject("value") ?: continue
            val chrono = if (index < chronology.length()) {
                chronology.optJSONObject(index)?.optJSONObject("value") ?: JSONObject()
            } else {
                JSONObject()
            }
            val losslessValue = losslessComponents
                ?.takeIf { index < it.size() }
                ?.get(index)
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject
                ?.get("value")
                ?.takeIf { !it.isJsonNull }
            val normalized = if (parts[1] < 15) {
                val upgradedValue = LegacyUpgrade.upgrade(losslessValue)
                if (upgradedValue != null) {
                    JSONObject(upgradedValue.toString())
                } else {
                    upgraded(JSONObject(raw.toString())) as JSONObject
                }
            } else {
                JSONObject(raw.toString())
            }
            val source = if (parts[1] < 15) {
                LegacyUpgrade.upgrade(losslessValue)
            } else {
                losslessValue
            }
            val layer = chronology(chrono)
            indexed.add(chrono.optInt("t", index) to Element(normalized, layer, source = source))
        }
        snapshot = store
        sourceSnapshot = losslessStore
        snapshot.remove("stroke_components")
        snapshot.remove("chrono_components")
        snapshot.remove("chrono_counter")
        title = snapshot.optString("android_title").ifEmpty { snapshot.optString("ipad_title") }
            .ifEmpty { "Untitled" }
        elementList.clear()
        elementList.addAll(indexed.sortedBy { it.first }.map { it.second })
        undoStates.clear()
        redoStates.clear()
        revision++
        dirty = false
    }

    fun load(source: File) {
        decode(source.readBytes())
        file = source
        if (title.isEmpty() || title == "Untitled") title = source.nameWithoutExtension
        dirty = false
    }

    fun save(target: File) {
        RnoteFile.writeAtomically(target, encode())
        file = target
        notifyPersisted()
    }

    /** Marks the content as unsaved, for example after a recovery load. */
    fun markDirty() {
        dirty = true
    }

    /** Marks the current content as persisted after a stream save. */
    fun markSaved() {
        notifyPersisted()
    }

    private fun notifyPersisted() {
        dirty = false
        revision++
        onChanged?.invoke()
    }

    companion object {
        private fun chronology(value: JSONObject): Any {
            val layer = value.opt("layer") ?: return JSONObject().put("user_layer", 0)
            return layer
        }

        fun defaultSnapshot(): JSONObject {
            val background = JSONObject()
                .put("color", colorJson(0xFFFFFFFF.toInt()))
                .put("pattern", "dots")
                .put("pattern_size", JSONArray().put(32).put(32))
                .put("pattern_color", colorJson(0xFFCCE5FF.toInt()))
            val config = JSONObject()
                .put("layout", "infinite")
                .put(
                    "format",
                    JSONObject().put("width", 794).put("height", 1123).put("dpi", 96)
                        .put("orientation", "portrait"),
                )
                .put("background", background)
            return JSONObject()
                .put(
                    "document",
                    JSONObject().put("x", 0).put("y", 0).put("width", 794).put("height", 1123)
                        .put("config", config),
                )
                .put(
                    "camera",
                    JSONObject().put("offset", JSONArray().put(0).put(0))
                        .put("size", JSONArray().put(1000).put(800)).put("zoom", 1),
                )
        }

        fun brush(
            points: List<InkPoint>,
            color: Int,
            width: Float,
            marker: Boolean = false,
            styleName: String = "smooth",
            curve: String = "linear",
            seed: Long = 1,
            fill: Int? = null,
        ): Element {
            require(points.isNotEmpty()) { "A brush stroke needs at least one sample." }
            val style = JSONObject()
                .put("stroke_width", width.toDouble())
                .put("stroke_color", colorJson(color))
                .put("fill_color", fill?.let(::colorJson) ?: JSONObject.NULL)
                .put("pressure_curve", if (marker) "const" else curve)
                .put("line_style", "solid")
                .put("line_cap", if (marker) "straight" else "rounded")
            if (styleName == "textured") {
                style.put("density", 5.0)
                style.put("seed", seed)
            }
            val path = JSONObject().put("start", points[0].toJson())
            val segments = JSONArray()
            for (point in points.drop(1)) {
                segments.put(JSONObject().put("lineto", JSONObject().put("end", point.toJson())))
            }
            path.put("segments", segments)
            val raw = JSONObject().put(
                "brushstroke",
                JSONObject().put("path", path)
                    .put("style", JSONObject().put(if (marker) "smooth" else styleName, style)),
            )
            val layer: Any = if (marker) "highlighter" else JSONObject().put("user_layer", 0)
            return Element(raw, layer)
        }

        private fun upgradeDocumentConfig(store: JSONObject) {
            val document = store.optJSONObject("document") ?: return
            val config = JSONObject()
            config.put("format", document.remove("format") ?: JSONObject())
            config.put("background", document.remove("background") ?: JSONObject())
            config.put("layout", document.remove("layout") ?: "infinite")
            document.remove("snap_positions")
            document.put("config", config)
        }

        private fun affineFromTransform(old: JSONObject): JSONArray {
            val matrix = old.optJSONArray("affine") ?: return JSONArray()
            if (matrix.length() == 9) {
                return JSONArray()
                    .put(matrix.optDouble(0, 1.0)).put(matrix.optDouble(1, 0.0))
                    .put(matrix.optDouble(3, 0.0)).put(matrix.optDouble(4, 1.0))
                    .put(matrix.optDouble(6, 0.0)).put(matrix.optDouble(7, 0.0))
            }
            return matrix
        }

        /** Upgrades pre-0.15 pen paths and transforms, as the iPad reader does. */
        private fun upgraded(value: Any?): Any? {
            if (value is JSONObject) {
                val objectValue = JSONObject(value.toString())
                val path = objectValue.optJSONArray("path")
                if (path != null && path.length() > 0) {
                    val first = path.optJSONObject(0)
                    val firstKey = first?.keys()?.asSequence()?.firstOrNull()
                    val firstBody = firstKey?.let { first?.optJSONObject(it) }
                    val start = firstBody?.opt("element") ?: firstBody?.opt("start")
                    if (start != null && start != JSONObject.NULL) {
                        val segments = JSONArray()
                        for (index in 0 until path.length()) {
                            val segment = path.optJSONObject(index) ?: continue
                            val key = segment.keys().asSequence().firstOrNull() ?: continue
                            val body = segment.optJSONObject(key) ?: continue
                            if (key == "dot") {
                                segments.put(
                                    JSONObject().put(
                                        "lineto",
                                        JSONObject().put("end", body.opt("element") ?: JSONObject()),
                                    ),
                                )
                                continue
                            }
                            body.remove("start")
                            val name = when (key) {
                                "line" -> "lineto"
                                "quadbez" -> "quadbezto"
                                "cubbez" -> "cubbezto"
                                else -> key
                            }
                            segments.put(JSONObject().put(name, body))
                        }
                        objectValue.put("path", JSONObject().put("start", start)
                            .put("segments", segments))
                    }
                }
                val oldTransform = objectValue.optJSONObject("transform")
                if (oldTransform != null) {
                    objectValue.remove("transform")
                    objectValue.put("affine", affineFromTransform(oldTransform))
                }
                for (key in objectValue.keys().asSequence().toList()) {
                    objectValue.put(key, upgraded(objectValue.opt(key)) ?: JSONObject.NULL)
                }
                return objectValue
            }
            if (value is JSONArray) {
                val array = JSONArray()
                for (index in 0 until value.length()) {
                    array.put(upgraded(value.opt(index)) ?: JSONObject.NULL)
                }
                return array
            }
            return value
        }
    }
}
