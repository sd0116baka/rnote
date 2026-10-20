package org.rnote.android.editor

import android.content.Context

/** Persists editor preferences that must survive an app restart. */
class EditorSettings(context: Context) {
    private val preferences =
        context.getSharedPreferences("rnote-editor", Context.MODE_PRIVATE)

    fun loadInto(state: EditorState) {
        preferences.getString(KEY_INPUT_MODE, null)
            ?.let { runCatching { InputMode.valueOf(it) }.getOrNull() }
            ?.let(state::setInputMode)
        preferences.getString(KEY_ERASER_STYLE, null)
            ?.let { runCatching { EraserStyle.valueOf(it) }.getOrNull() }
            ?.let(state::setEraserStyle)
        if (preferences.contains(KEY_ERASER_WIDTH)) {
            state.setEraserWidth(preferences.getFloat(KEY_ERASER_WIDTH, EditorState.ERASER_WIDTH_DEFAULT))
        }
    }

    fun saveInputMode(mode: InputMode) {
        preferences.edit().putString(KEY_INPUT_MODE, mode.name).apply()
    }

    fun saveEraserStyle(style: EraserStyle) {
        preferences.edit().putString(KEY_ERASER_STYLE, style.name).apply()
    }

    /** Stores a recent document URI and name, newest first. */
    fun saveRecent(uri: String, name: String) {
        val entries = recentDocuments()
            .filterNot { it.first == uri }
            .toMutableList()
        entries.add(0, uri to name)
        while (entries.size > MAX_RECENT) entries.removeAt(entries.lastIndex)
        val array = org.json.JSONArray()
        for ((entryUri, entryName) in entries) {
            array.put(
                org.json.JSONObject().put("uri", entryUri).put("name", entryName),
            )
        }
        preferences.edit().putString(KEY_RECENT, array.toString()).apply()
    }

    fun recentDocuments(): List<Pair<String, String>> {
        val stored = preferences.getString(KEY_RECENT, null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(stored)
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val uri = entry.optString("uri")
                if (uri.isEmpty()) return@mapNotNull null
                uri to entry.optString("name", uri)
            }
        }.getOrDefault(emptyList())
    }

    fun saveEraserWidth(width: Float) {
        preferences.edit().putFloat(KEY_ERASER_WIDTH, width).apply()
    }

    private companion object {
        const val KEY_INPUT_MODE = "input_mode"
        const val KEY_ERASER_STYLE = "eraser_style"
        const val KEY_ERASER_WIDTH = "eraser_width"
        const val KEY_RECENT = "recent_documents"
        const val MAX_RECENT = 8
    }
}
