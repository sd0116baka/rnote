package org.rnote.android.editor

import android.content.Context

/** Persists editor preferences that must survive an app restart. */
class EditorSettings(context: Context) {
    private val preferences =
        context.getSharedPreferences("rnote-editor", Context.MODE_PRIVATE)

    fun loadInto(state: EditorState) {
        val stored = preferences.getString(KEY_INPUT_MODE, null) ?: return
        val mode = runCatching { InputMode.valueOf(stored) }.getOrNull() ?: return
        state.setInputMode(mode)
    }

    fun saveInputMode(mode: InputMode) {
        preferences.edit().putString(KEY_INPUT_MODE, mode.name).apply()
    }

    private companion object {
        const val KEY_INPUT_MODE = "input_mode"
    }
}
