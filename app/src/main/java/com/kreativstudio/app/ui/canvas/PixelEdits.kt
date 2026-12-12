package com.kreativstudio.app.ui.canvas

import android.graphics.*
import android.util.Base64
import com.kreativstudio.app.model.*
import java.io.ByteArrayOutputStream
import kotlin.math.*

/** A fill or imported image remains a movable project element, including in offline copies. */
internal fun Bitmap.asMark(p: KreativProject, opacity: Float = 1f): CanvasElement {
    val data =
        ByteArrayOutputStream().use {
            check(compress(Bitmap.CompressFormat.PNG, 100, it))
            Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
        }
    val scale = min(p.widthPx.toFloat() / width, p.heightPx.toFloat() / height)
    val x = (p.widthPx - width * scale) / 2
    val y = (p.heightPx - height * scale) / 2
    return CanvasElement(
        layerId = p.activeLayerId,
        tool = ToolType.FILL,
        colorArgb = 0L,
        points = listOf(StrokePoint(x, y), StrokePoint(p.widthPx - x, p.heightPx - y)),
        width = 1f,
        opacity = opacity,
        raster = data,
    )
}

internal fun fillMask(pixels: IntArray, w: Int, seed: Int, color: Int, tolerance: Int) {
    val base = pixels[seed]
    val seen = java.util.BitSet(pixels.size)
    val queue = IntArray(pixels.size)
    var start = 0
    var end = 0
    fun visit(i: Int) {
        if (seen[i]) return
        seen.set(i)
        val v = pixels[i]
        for (shift in 0..24 step 8) {
            if (abs(((v ushr shift) and 255) - ((base ushr shift) and 255)) > tolerance) return
        }
        queue[end++] = i
    }
    visit(seed)
    while (start < end) {
        val i = queue[start++]
        if (i % w > 0) visit(i - 1)
        if (i % w < w - 1) visit(i + 1)
        if (i >= w) visit(i - w)
        if (i + w < pixels.size) visit(i + w)
    }
    pixels.fill(0)
    for (i in 0 until end) pixels[queue[i]] = color
}

internal fun region(
    p: KreativProject,
    at: StrokePoint,
    color: Int,
    opacity: Float,
    tolerance: Int,
): CanvasElement {
    val w = p.widthPx
    val h = p.heightPx
    require(w.toLong() * h in 1..8388608L) { "Region fill supports canvases up to 8 megapixels." }
    val b = Artwork.bitmap(p, max(w, h))
    try {
        val pixels = IntArray(w * h)
        b.getPixels(pixels, 0, w, 0, 0, w, h)
        fillMask(
            pixels,
            w,
            at.y.toInt().coerceIn(0, h - 1) * w + at.x.toInt().coerceIn(0, w - 1),
            color,
            tolerance,
        )
        b.setPixels(pixels, 0, w, 0, 0, w, h)
        return b.asMark(p, opacity)
    } finally {
        b.recycle()
    }
}

/** Sample the visible paint under the tip, then carry it forward into a transparent overlay. */
internal fun draggedPaint(project: KreativProject, marks: List<CanvasElement>): CanvasElement {
    require(project.widthPx.toLong() * project.heightPx <= 8388608L) {
        "Smudge supports up to 8 megapixels."
    }
    val sample = Artwork.bitmap(project, max(project.widthPx, project.heightPx))
    val output = Bitmap.createBitmap(sample.width, sample.height, Bitmap.Config.ARGB_8888)
    try {
        val paper = Canvas(output)
        val source = Canvas(sample)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (mark in marks) {
            if (mark.points.isEmpty()) continue
            fun pick(x: Float, y: Float) =
                sample.getPixel(
                    x.toInt().coerceIn(0, sample.width - 1),
                    y.toInt().coerceIn(0, sample.height - 1),
                )
            var x = mark.points.first().x
            var y = mark.points.first().y
            var pigment = pick(x, y)
            for (to in mark.points.drop(1)) {
                val r = max(1f, mark.width * to.pressure / 2)
                val n = ceil(hypot(to.x - x, to.y - y) / max(1f, r * .3f)).toInt().coerceIn(1, 256)
                val dx = (to.x - x) / n
                val dy = (to.y - y) / n
                repeat(n) {
                    x += dx
                    y += dy
                    val next = pick(x, y)
                    paint.shader =
                        RadialGradient(
                            x,
                            y,
                            r,
                            pigment,
                            pigment and 0xffffff,
                            Shader.TileMode.CLAMP,
                        )
                    paint.alpha = (mark.opacity * 180).roundToInt()
                    paper.drawCircle(x, y, r, paint)
                    source.drawCircle(x, y, r, paint)
                    pigment = androidx.core.graphics.ColorUtils.blendARGB(pigment, next, .12f)
                }
            }
        }
        return output.asMark(project)
    } finally {
        sample.recycle()
        output.recycle()
    }
}
