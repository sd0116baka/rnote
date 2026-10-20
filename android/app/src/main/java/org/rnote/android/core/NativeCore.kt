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
    private external fun nativeSvgPng(input: ByteArray, maxDimension: Int): ByteArray?
    private external fun nativeSvgSize(input: ByteArray): FloatArray?
    private external fun nativeSvgPaths(input: ByteArray): String?
    private external fun nativeTextLayout(input: ByteArray): String?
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

    /** Rasterizes SVG data to PNG bytes. Original vector data stays in the file. */
    fun svgPng(svg: String, maxDimension: Int = 1024): ByteArray? {
        if (!loaded) return null
        return runCatching { nativeSvgPng(svg.toByteArray(Charsets.UTF_8), maxDimension) }
            .getOrNull()
    }

    /** Intrinsic SVG size as `[width, height]`, or null when invalid. */
    fun svgSize(svg: String): FloatArray? {
        if (!loaded) return null
        return runCatching { nativeSvgSize(svg.toByteArray(Charsets.UTF_8)) }.getOrNull()
    }

    /**
     * Converts SVG data to flat fill/stroke path commands for vector drawing.
     * Returns null when the SVG cannot be parsed. The `fallback` flag inside
     * the result reports features that need rasterization instead.
     */
    fun svgPaths(svg: String): JSONObject? {
        if (!loaded) return null
        val text = runCatching { nativeSvgPaths(svg.toByteArray(Charsets.UTF_8)) }.getOrNull()
            ?: return null
        return runCatching { JSONObject(text) }.getOrNull()?.takeIf { !it.has("error") }
    }

    /**
     * Shapes and lays out text with the shared Rust layout. Returns per-line
     * baselines and per-cluster positions, or null when unavailable.
     */
    fun textLayout(request: JSONObject): JSONObject? {
        if (!loaded) return null
        val text = runCatching {
            nativeTextLayout(request.toString().toByteArray(Charsets.UTF_8))
        }.getOrNull() ?: return null
        return runCatching { JSONObject(text) }.getOrNull()?.takeIf { !it.has("error") }
    }

    /** Replays pointer events through the upstream shape state machines. */
    fun buildShape(input: JSONObject): JSONObject? = call { nativeBuildShape(input.toString()) }

    private inline fun call(block: () -> String?): JSONObject? {
        if (!loaded) return null
        val text = runCatching(block).getOrNull() ?: return null
        return runCatching { JSONObject(text) }.getOrNull()
    }
}
