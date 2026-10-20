package org.rnote.android.model

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import org.json.JSONObject

/**
 * Gson keeps every JSON number as the literal from the file. org.json turns
 * numbers that do not fit into a signed long into doubles, which corrupts
 * upstream `u64` fields such as brush seeds and makes the desktop app reject
 * the saved file.
 */
internal object RawJson {
    fun parseObject(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    fun parseElement(text: String): JsonElement = JsonParser.parseString(text)

    fun of(value: Any?): JsonElement = when (value) {
        is JsonElement -> value
        is JSONObject -> parseElement(value.toString())
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        null -> JsonNull.INSTANCE
        else -> parseElement(value.toString())
    }
}
