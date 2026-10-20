package org.rnote.android.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject

/**
 * Upgrades pre-0.15 stroke JSON on the lossless Gson tree.
 *
 * The org.json based upgrade path would turn 64 bit values (for example brush
 * seeds) into doubles, so older files could not be saved for the desktop app.
 * Old pen paths have `line`/`quadbez`/`cubbez`/`dot` segments and a
 * `transform` matrix; both are rewritten here without touching other numbers.
 */
internal object LegacyUpgrade {
    fun upgrade(value: JsonElement?): JsonElement? {
        if (value == null) return null
        if (value.isJsonArray) {
            val array = JsonArray()
            for (element in value.asJsonArray) array.add(upgrade(element))
            return array
        }
        if (!value.isJsonObject) return value
        val valueObject = value.asJsonObject
        val path = valueObject.get("path")
        if (path != null && path.isJsonArray && path.asJsonArray.size() > 0) {
            val first = path.asJsonArray.get(0)
            if (first.isJsonObject) {
                val firstEntry = first.asJsonObject.entrySet().firstOrNull()
                val firstBody = firstEntry?.value?.takeIf { it.isJsonObject }?.asJsonObject
                val start = firstBody?.get("element") ?: firstBody?.get("start")
                if (start != null && !start.isJsonNull) {
                    val segments = JsonArray()
                    for (item in path.asJsonArray) {
                        if (!item.isJsonObject) continue
                        val segment = item.asJsonObject
                        val entry = segment.entrySet().firstOrNull() ?: continue
                        val key = entry.key
                        val body = entry.value.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        if (key == "dot") {
                            val end = body.get("element") ?: JsonNull.INSTANCE
                            val lineto = JsonObject().apply { add("end", end) }
                            segments.add(JsonObject().apply { add("lineto", lineto) })
                            continue
                        }
                        body.remove("start")
                        val name = when (key) {
                            "line" -> "lineto"
                            "quadbez" -> "quadbezto"
                            "cubbez" -> "cubbezto"
                            else -> key
                        }
                        segments.add(JsonObject().apply { add(name, body) })
                    }
                    val newPath = JsonObject()
                    newPath.add("start", start)
                    newPath.add("segments", segments)
                    valueObject.add("path", newPath)
                }
            }
        }
        val transform = valueObject.get("transform")
        if (transform != null && transform.isJsonObject) {
            valueObject.remove("transform")
            valueObject.add("affine", affineFromTransform(transform.asJsonObject))
        }
        for (key in valueObject.keySet().toList()) {
            upgrade(valueObject.get(key))?.let { valueObject.add(key, it) }
        }
        return valueObject
    }

    private fun affineFromTransform(old: JsonObject): JsonElement {
        val matrix = old.get("affine") ?: return JsonArray()
        if (!matrix.isJsonArray) return matrix
        val values = matrix.asJsonArray
        if (values.size() != 9) return matrix
        return JsonArray().apply {
            add(values[0])
            add(values[1])
            add(values[3])
            add(values[4])
            add(values[6])
            add(values[7])
        }
    }
}
