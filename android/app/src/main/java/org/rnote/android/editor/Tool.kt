package org.rnote.android.editor

/** Tools available in the minimal tablet editor. */
enum class Tool { PEN, MARKER, ERASER, HAND }

/**
 * Default input matches the iPad app: a finger moves the canvas and a stylus
 * uses the current tool. Finger draw mode exists for devices without a stylus
 * and for emulator verification; it needs two fingers to pan.
 */
enum class InputMode { FINGER_PAN_PENCIL_DRAW, FINGER_AND_PENCIL_DRAW }
