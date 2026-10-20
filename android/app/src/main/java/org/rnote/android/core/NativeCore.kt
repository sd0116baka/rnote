package org.rnote.android.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * The upstream Rnote drawing core, compiled for Android.
 *
 * The native side returns platform-neutral display lists and stroke models.
 * All geometry rules stay in the Rust core; Kotlin only converts.
 */
object NativeCore {
    private val loaded: Boolean by lazy {
        runCatching { System.loadLibrary("rnote_jni") }.isSuccess
    }

    private external fun nativeCompose(input: String): String?
    private external fun nativeBuildPath(input: String, mode: Int): String?
    private external fun nativeBuildShape(input: String): String?
    private external fun nativeTransform(input: String): String?
    private external fun nativeCoreVersion(): String?

    fun isAvailable(): Boolean = loaded

    fun version(): String =
        if (loaded) runCatching { nativeCoreVersion() }.getOrNull() ?: "unavailable" else "unavailable"

    /** Composes a brushstroke or shapestroke object into drawing commands. */
    fun compose(raw: JSONObject): JSONObject? = compose(raw.toString())

    /** Composes from the original JSON text, so large numbers stay exact. */
    fun compose(payload: String): JSONObject? = call { nativeCompose(payload) }

    /** Models captured samples with the upstream simple/curved/modeled builders. */
    fun buildPath(samples: JSONArray, mode: Int = 2): JSONObject? =
        call { nativeBuildPath(samples.toString(), mode) }

    /**
     * Applies translate, scale and rotate ops with the upstream geometry.
     * Returns the transformed stroke JSON text, or null on failure.
     */
    fun transform(payload: String, ops: JSONArray): String? {
        if (!loaded) return null
        // Build the request as text: reparsing the payload with org.json would
        // turn 64 bit numbers into doubles.
        val request = "{\"value\":$payload,\"ops\":${ops}}"
        val text = runCatching { nativeTransform(request) }.getOrNull() ?: return null
        val result = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (result.has("error")) return null
        return text
    }

    /** Replays pointer events through the upstream shape state machines. */
    fun buildShape(input: JSONObject): JSONObject? = call { nativeBuildShape(input.toString()) }

    private inline fun call(block: () -> String?): JSONObject? {
        if (!loaded) return null
        val text = runCatching(block).getOrNull() ?: return null
        return runCatching { JSONObject(text) }.getOrNull()
    }
}
