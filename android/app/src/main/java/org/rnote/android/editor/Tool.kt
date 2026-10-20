package org.rnote.android.editor

/** Tools available in the minimal tablet editor. */
enum class Tool { PEN, MARKER, SHAPER, ERASER, SELECT, TEXT, HAND }

/**
 * Default input matches the iPad app: a finger moves the canvas and a stylus
 * uses the current tool. Finger draw mode exists for devices without a stylus
 * and for emulator verification; it needs two fingers to pan.
 */
enum class InputMode { FINGER_PAN_PENCIL_DRAW, FINGER_AND_PENCIL_DRAW }

/**
 * Eraser behavior, matching the upstream desktop `EraserStyle`.
 * The desktop default is trashing whole colliding strokes.
 */
enum class EraserStyle {
    TRASH_COLLIDING_STROKES,
    SPLIT_COLLIDING_STROKES,
    ;

    /** Upstream serde name, also used by the automation entry. */
    val key: String
        get() = when (this) {
            TRASH_COLLIDING_STROKES -> "trash_colliding_strokes"
            SPLIT_COLLIDING_STROKES -> "split_colliding_strokes"
        }

    companion object {
        fun fromKey(value: String): EraserStyle? = when (value.trim().lowercase()) {
            "trash", "trash_colliding_strokes", "whole", "whole_stroke" -> TRASH_COLLIDING_STROKES
            "split", "split_colliding_strokes" -> SPLIT_COLLIDING_STROKES
            else -> null
        }
    }
}
