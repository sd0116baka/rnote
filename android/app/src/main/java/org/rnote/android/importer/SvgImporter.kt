package org.rnote.android.importer

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.model.RnoteError

/** Imports an SVG file as a downstream vector image object. */
object SvgImporter {
    private const val MAX_SVG_BYTES = 20 * 1024 * 1024

    fun import(context: Context, uri: Uri): JSONObject {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw RnoteError("Could not open the SVG.")
        if (bytes.size > MAX_SVG_BYTES) throw RnoteError("The SVG is too large.")
        val text = bytes.toString(Charsets.UTF_8)
        val size = NativeCore.svgSize(text) ?: throw RnoteError("Could not read the SVG.")
        val width = size[0]
        val height = size[1]
        if (width <= 0f || height <= 0f) throw RnoteError("The SVG has no size.")
        val halfExtents = JSONArray().put((width / 2f).toDouble()).put((height / 2f).toDouble())
        val affine = JSONArray()
            .put(1).put(0).put(0).put(1)
            .put((width / 2f).toDouble())
            .put((height / 2f).toDouble())
        return JSONObject().put(
            "vectorimage",
            JSONObject()
                .put("svg_data", text)
                .put(
                    "intrinsic_size",
                    JSONArray().put(width.toDouble()).put(height.toDouble()),
                )
                .put(
                    "rectangle",
                    JSONObject()
                        .put("cuboid", JSONObject().put("half_extents", halfExtents))
                        .put("affine", affine),
                ),
        )
    }
}
