package com.kreativstudio.app.ui.canvas

import android.graphics.*
import android.util.Base64
import android.util.LruCache
import com.kreativstudio.app.model.*
import kotlin.math.*

/** All outputs use the same layer order, alpha compositing, text metrics and brush marks. */
object Artwork {
    private val decoded =
        object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

    private fun image(data: String): Bitmap? {
        decoded.get(data)?.let {
            return it
        }
        return runCatching {
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
                require(info.outWidth.toLong() * info.outHeight in 1..16777216L)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { decoded.put(data, it) }
            }
            .getOrNull()
    }

    fun layers(
        canvas: Canvas,
        p: KreativProject,
        count: Int = p.elements.size,
        moved: CanvasElement? = null,
        preview: CanvasElement? = null,
    ) {
        val groups = p.elements.subList(0, count).groupBy { it.layerId }
        for (layer in p.layers) {
            if (!layer.isVisible || layer.opacity <= 0f) continue
            val marks = groups[layer.id].orEmpty()
            val live = preview?.takeIf { it.layerId == layer.id && !layer.isLocked }
            val isolate =
                layer.opacity < 1f ||
                    live?.tool == ToolType.ERASER ||
                    marks.any { it.tool == ToolType.ERASER }
            if (isolate)
                canvas.saveLayerAlpha(
                    0f,
                    0f,
                    p.widthPx.toFloat(),
                    p.heightPx.toFloat(),
                    (255 * layer.opacity).roundToInt().coerceIn(0, 255),
                )
            for (mark in marks) drawElement(canvas, if (moved?.id == mark.id) moved else mark)
            if (live != null) drawElement(canvas, live)
            if (isolate) canvas.restore()
        }
    }

    fun bitmap(p: KreativProject, maxSide: Int, paper: Boolean = true): Bitmap {
        val ratio = minOf(1f, maxSide.toFloat() / max(p.widthPx, p.heightPx))
        val b =
            Bitmap.createBitmap(
                (p.widthPx * ratio).roundToInt().coerceAtLeast(1),
                (p.heightPx * ratio).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        val c = Canvas(b)
        if (paper) c.drawColor(p.backgroundArgb.toInt())
        c.scale(ratio, ratio)
        layers(c, p)
        return b
    }

    private fun drawElement(canvas: Canvas, element: CanvasElement) {
        if (element.points.isEmpty()) return
        val paint =
            Paint().apply {
                reset()
                isAntiAlias = true
                color = element.colorArgb.toInt()
                alpha = (255f * element.opacity).toInt().coerceIn(0, 255)
                strokeWidth = element.width
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                style = Paint.Style.STROKE
            }
        when (element.tool) {
            ToolType.ERASER -> paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            ToolType.WATERCOLOR -> paint.alpha = (paint.alpha * .42f).toInt()
            ToolType.MARKER -> paint.alpha = (paint.alpha * .7f).toInt()
            ToolType.CHARCOAL -> paint.alpha = (paint.alpha * .78f).toInt()
            ToolType.SMUDGE -> paint.alpha = (paint.alpha * .18f).toInt()
            else -> Unit
        }
        val a = element.points.first()
        val b = element.points.last()
        element.raster?.let { data ->
            image(data)?.let {
                paint.isFilterBitmap = true
                val adjustment = ColorMatrix().apply { setSaturation(element.saturation) }
                val k = element.contrast
                val shift = element.brightness + 128 * (1 - k)
                adjustment.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            k,
                            0f,
                            0f,
                            0f,
                            shift,
                            0f,
                            k,
                            0f,
                            0f,
                            shift,
                            0f,
                            0f,
                            k,
                            0f,
                            shift,
                            0f,
                            0f,
                            0f,
                            1f,
                            0f,
                        )
                    )
                )
                paint.colorFilter = ColorMatrixColorFilter(adjustment)
                canvas.save()
                val cx = (a.x + b.x) / 2
                val cy = (a.y + b.y) / 2
                canvas.rotate(element.rotation, cx, cy)
                canvas.scale(element.scale, element.scale, cx, cy)
                canvas.drawBitmap(it, null, normalizedRect(a, b), paint)
                canvas.restore()
            }
            return
        }
        when (element.tool) {
            ToolType.LINE,
            ToolType.ARROW -> {
                canvas.drawLine(a.x, a.y, b.x, b.y, paint)
                if (element.tool == ToolType.ARROW) drawArrowHead(canvas, a, b, paint)
            }
            ToolType.RECTANGLE -> canvas.drawRect(normalizedRect(a, b), paint)
            ToolType.ELLIPSE -> canvas.drawOval(normalizedRect(a, b), paint)
            ToolType.TRIANGLE -> {
                val rect = normalizedRect(a, b)
                val path =
                    Path().apply {
                        moveTo(rect.centerX(), rect.top)
                        lineTo(rect.right, rect.bottom)
                        lineTo(rect.left, rect.bottom)
                        close()
                    }
                canvas.drawPath(path, paint)
            }
            ToolType.POLYGON -> drawRegularPolygon(canvas, normalizedRect(a, b), 6, paint)
            ToolType.STAR -> drawStar(canvas, normalizedRect(a, b), paint)
            ToolType.ARC -> canvas.drawArc(normalizedRect(a, b), 200f, 300f, false, paint)
            ToolType.TEXT -> {
                paint.style = Paint.Style.FILL
                paint.textSize = element.width.coerceAtLeast(12f)
                paint.typeface =
                    Typeface.create(
                        element.font,
                        (if (element.bold) 1 else 0) + (if (element.italic) 2 else 0),
                    )
                paint.letterSpacing = element.tracking
                canvas.save()
                canvas.rotate(element.rotation, a.x, a.y)
                val lineHeight = paint.fontSpacing * element.leading
                (element.text ?: "").lineSequence().forEachIndexed { index, line ->
                    canvas.drawText(line, a.x, a.y + lineHeight * index, paint)
                }
                canvas.restore()
            }
            ToolType.WATERCOLOR -> drawWatercolor(canvas, element, paint)
            ToolType.CHARCOAL -> drawCharcoal(canvas, element, paint)
            else -> drawVariableStroke(canvas, element, paint)
        }
    }

    private fun drawVariableStroke(canvas: Canvas, element: CanvasElement, paint: Paint) {
        if (element.points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(element.points[0].x, element.points[0].y, element.width / 2f, paint)
            return
        }
        for (i in 1 until element.points.size) {
            val a = element.points[i - 1]
            val b = element.points[i]
            val pressure = ((a.pressure + b.pressure) / 2f).coerceIn(.12f, 1.5f)
            val tiltBoost =
                1f +
                    ((a.tilt + b.tilt) / 2f).coerceIn(0f, 1.4f) *
                        if (element.tool == ToolType.PENCIL) 1.4f else .35f
            paint.strokeWidth = element.width * pressure * tiltBoost
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
    }

    private fun drawWatercolor(canvas: Canvas, element: CanvasElement, paint: Paint) {
        val originalAlpha = paint.alpha
        val originalWidth = element.width
        repeat(3) { pass ->
            paint.alpha = (originalAlpha * (0.52f - pass * .11f)).toInt().coerceAtLeast(8)
            paint.strokeWidth = originalWidth * (1f + pass * .22f)
            drawVariableStroke(canvas, element.copy(width = paint.strokeWidth), paint)
        }
    }

    private fun drawCharcoal(canvas: Canvas, element: CanvasElement, paint: Paint) {
        drawVariableStroke(canvas, element, paint)
        paint.alpha = (paint.alpha * .35f).toInt()
        paint.strokeWidth = (element.width * .18f).coerceAtLeast(1f)
        element.points.forEachIndexed { index, point ->
            val jitter = sin(index * 1.73).toFloat() * element.width * .32f
            canvas.drawPoint(point.x + jitter, point.y - jitter * .4f, paint)
        }
    }

    private fun drawRegularPolygon(canvas: Canvas, rect: RectF, sides: Int, paint: Paint) {
        if (rect.width() <= 0f || rect.height() <= 0f || sides < 3) return
        val path = Path()
        val radiusX = rect.width() / 2f
        val radiusY = rect.height() / 2f
        repeat(sides) { index ->
            val angle = -PI / 2.0 + 2.0 * PI * index / sides
            val x = rect.centerX() + cos(angle).toFloat() * radiusX
            val y = rect.centerY() + sin(angle).toFloat() * radiusY
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawStar(canvas: Canvas, rect: RectF, paint: Paint) {
        if (rect.width() <= 0f || rect.height() <= 0f) return
        val path = Path()
        val outerX = rect.width() / 2f
        val outerY = rect.height() / 2f
        repeat(10) { index ->
            val radiusScale = if (index % 2 == 0) 1f else .43f
            val angle = -PI / 2.0 + PI * index / 5.0
            val x = rect.centerX() + cos(angle).toFloat() * outerX * radiusScale
            val y = rect.centerY() + sin(angle).toFloat() * outerY * radiusScale
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawArrowHead(canvas: Canvas, a: StrokePoint, b: StrokePoint, paint: Paint) {
        val angle = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
        val size = (paint.strokeWidth * 4f).coerceAtLeast(18f)
        val left = angle + PI * .82
        val right = angle - PI * .82
        canvas.drawLine(
            b.x,
            b.y,
            b.x + cos(left).toFloat() * size,
            b.y + sin(left).toFloat() * size,
            paint,
        )
        canvas.drawLine(
            b.x,
            b.y,
            b.x + cos(right).toFloat() * size,
            b.y + sin(right).toFloat() * size,
            paint,
        )
    }

    private fun normalizedRect(a: StrokePoint, b: StrokePoint) =
        RectF(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
}
