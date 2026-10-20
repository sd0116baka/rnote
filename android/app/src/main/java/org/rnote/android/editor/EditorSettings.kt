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

    fun saveEraserWidth(width: Float) {
        preferences.edit().putFloat(KEY_ERASER_WIDTH, width).apply()
    }

    private companion object {
        const val KEY_INPUT_MODE = "input_mode"
        const val KEY_ERASER_STYLE = "eraser_style"
        const val KEY_ERASER_WIDTH = "eraser_width"
    }
}
