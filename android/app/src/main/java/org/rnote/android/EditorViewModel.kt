package org.rnote.android

import androidx.lifecycle.ViewModel
import org.rnote.android.editor.EditorState

/**
 * Keeps the open documents and their undo history when Android recreates the
 * Activity, for example on rotation or window resize. Every tab owns one
 * independent [EditorState].
 */
class EditorViewModel : ViewModel() {
    private val tabs = mutableListOf(EditorState())

    var activeIndex = 0
        private set
    var settingsLoaded = false
    var recoveryChecked = false

    val active: EditorState get() = tabs[activeIndex]
    val tabCount: Int get() = tabs.size

    fun stateAt(index: Int): EditorState? = tabs.getOrNull(index)

    fun states(): List<EditorState> = tabs.toList()

    fun titles(): List<String> = tabs.map {
        it.document.file?.name ?: "${it.document.title}.rnote"
    }

    fun dirtyFlags(): List<Boolean> = tabs.map { it.document.dirty }

    fun newTab(): EditorState {
        tabs.add(EditorState())
        activeIndex = tabs.lastIndex
        return active
    }

    fun selectTab(index: Int): Boolean {
        if (index !in tabs.indices) return false
        activeIndex = index
        return true
    }

    /** Closes a tab, keeping at least one open. */
    fun closeTab(index: Int): Boolean {
        if (tabs.size <= 1 || index !in tabs.indices) return false
        tabs.removeAt(index)
        if (activeIndex > index) activeIndex--
        activeIndex = activeIndex.coerceIn(0, tabs.lastIndex)
        return true
    }
}
