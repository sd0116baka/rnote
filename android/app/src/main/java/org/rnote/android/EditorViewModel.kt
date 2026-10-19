package org.rnote.android

import androidx.lifecycle.ViewModel
import org.rnote.android.editor.EditorState

/**
 * Keeps the open document and undo history when Android recreates the
 * Activity, for example on rotation or window resize.
 */
class EditorViewModel : ViewModel() {
    val state = EditorState()
    var settingsLoaded = false
    var recoveryChecked = false
}
