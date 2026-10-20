package org.rnote.android.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.model.RnoteError
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.max

/**
 * Imports every PDF page as a bitmap image object, like the desktop document
 * import. Pages are rendered at 144 dpi and stacked vertically.
 */
object PdfImporter {
    private const val RENDER_SCALE = 2.0f
    private const val MAX_PAGE_PIXELS = 4096
    private const val MAX_PAGES = 50
    private const val PAGE_GAP = 20f
    private const val POINTS_TO_UNITS = 96f / 72f

    fun import(context: Context, uri: Uri): List<JSONObject> {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw RnoteError("Could not open the PDF.")
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (error: Exception) {
            descriptor.close()
            throw RnoteError("Could not read the PDF.")
        }
        val pages = mutableListOf<JSONObject>()
        try {
            var offsetY = 0f
            val pageCount = minOf(renderer.pageCount, MAX_PAGES)
            for (index in 0 until pageCount) {
                val page = renderer.openPage(index)
                try {
                    var widthPx = max(1, (page.width * RENDER_SCALE).toInt())
                    var heightPx = max(1, (page.height * RENDER_SCALE).toInt())
                    val longest = max(widthPx, heightPx)
                    if (longest > MAX_PAGE_PIXELS) {
                        val factor = MAX_PAGE_PIXELS.toFloat() / longest
                        widthPx = max(1, (widthPx * factor).toInt())
                        heightPx = max(1, (heightPx * factor).toInt())
                    }
                    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val buffer = ByteBuffer.allocate(widthPx * heightPx * 4)
                    bitmap.copyPixelsToBuffer(buffer)
                    bitmap.recycle()
                    val base64 = Base64.getEncoder().encodeToString(buffer.array())

                    val documentWidth = page.width * POINTS_TO_UNITS
                    val documentHeight = page.height * POINTS_TO_UNITS
                    val halfExtents = JSONArray()
                        .put((documentWidth / 2f).toDouble())
                        .put((documentHeight / 2f).toDouble())
                    val affine = JSONArray()
                        .put(1).put(0).put(0).put(1)
                        .put((documentWidth / 2f).toDouble())
                        .put((offsetY + documentHeight / 2f).toDouble())
                    pages.add(
                        JSONObject().put(
                            "bitmapimage",
                            JSONObject()
                                .put(
                                    "image",
                                    JSONObject()
                                        .put("data", base64)
                                        .put("pixel_width", widthPx)
                                        .put("pixel_height", heightPx),
                                )
                                .put(
                                    "rectangle",
                                    JSONObject()
                                        .put(
                                            "cuboid",
                                            JSONObject().put("half_extents", halfExtents),
                                        )
                                        .put("affine", affine),
                                ),
                        ),
                    )
                    offsetY += documentHeight + PAGE_GAP
                } finally {
                    page.close()
                }
            }
        } finally {
            renderer.close()
            descriptor.close()
        }
        return pages
    }
}
