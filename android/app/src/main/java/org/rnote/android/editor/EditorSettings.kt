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
        state.setBlockPinchZoom(preferences.getBoolean(KEY_BLOCK_PINCH_ZOOM, false))
        state.setSnapPositions(preferences.getBoolean(KEY_SNAP_POSITIONS, false))
        state.setExportWithBackground(preferences.getBoolean(KEY_EXPORT_BACKGROUND, true))
        state.setExportWithPattern(preferences.getBoolean(KEY_EXPORT_PATTERN, true))
        state.setExportOptimizePrinting(preferences.getBoolean(KEY_EXPORT_OPTIMIZE, false))
        state.setRespectBordersWhenPasting(preferences.getBoolean(KEY_RESPECT_BORDERS, false))
        if (preferences.contains(KEY_PEN_SOUNDS)) {
            state.setPenSoundsEnabled(preferences.getBoolean(KEY_PEN_SOUNDS, false))
        }
        if (preferences.contains(KEY_PEN_SOUND_VOLUME)) {
            state.setPenSoundVolume(preferences.getFloat(KEY_PEN_SOUND_VOLUME, 0.5f))
        }
    }

    fun saveInputMode(mode: InputMode) {
        preferences.edit().putString(KEY_INPUT_MODE, mode.name).apply()
    }

    fun saveWorkspaceFolder(uri: String, name: String) {
        preferences.edit()
            .putString(KEY_WORKSPACE_URI, uri)
            .putString(KEY_WORKSPACE_NAME, name)
            .apply()
    }

    fun clearWorkspaceFolder() {
        preferences.edit()
            .remove(KEY_WORKSPACE_URI)
            .remove(KEY_WORKSPACE_NAME)
            .apply()
    }

    fun workspaceFolder(): Pair<String, String>? {
        val uri = preferences.getString(KEY_WORKSPACE_URI, null) ?: return null
        val name = preferences.getString(KEY_WORKSPACE_NAME, null) ?: uri
        return uri to name
    }

    fun saveExportBackground(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_EXPORT_BACKGROUND, enabled).apply()
    }

    fun saveExportPattern(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_EXPORT_PATTERN, enabled).apply()
    }

    fun saveExportOptimizePrinting(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_EXPORT_OPTIMIZE, enabled).apply()
    }

    fun saveSnapPositions(snap: Boolean) {
        preferences.edit().putBoolean(KEY_SNAP_POSITIONS, snap).apply()
    }

    fun saveBlockPinchZoom(block: Boolean) {
        preferences.edit().putBoolean(KEY_BLOCK_PINCH_ZOOM, block).apply()
    }

    fun saveRespectBordersWhenPasting(respect: Boolean) {
        preferences.edit().putBoolean(KEY_RESPECT_BORDERS, respect).apply()
    }

    fun savePenSounds(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_PEN_SOUNDS, enabled).apply()
    }

    fun savePenSoundVolume(volume: Float) {
        preferences.edit().putFloat(KEY_PEN_SOUND_VOLUME, volume).apply()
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
        const val KEY_WORKSPACE_URI = "workspace_tree_uri"
        const val KEY_WORKSPACE_NAME = "workspace_tree_name"
        const val KEY_PEN_SOUNDS = "pen_sounds"
        const val KEY_BLOCK_PINCH_ZOOM = "block_pinch_zoom"
        const val KEY_SNAP_POSITIONS = "snap_positions"
        const val KEY_EXPORT_BACKGROUND = "export_with_background"
        const val KEY_EXPORT_PATTERN = "export_with_pattern"
        const val KEY_EXPORT_OPTIMIZE = "export_optimize_printing"
        const val KEY_RESPECT_BORDERS = "respect_borders_when_pasting"
        const val KEY_PEN_SOUND_VOLUME = "pen_sound_volume"
        const val MAX_RECENT = 8
    }
}
