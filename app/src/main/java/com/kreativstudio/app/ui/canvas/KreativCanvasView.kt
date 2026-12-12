package com.kreativstudio.app.ui.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.kreativstudio.app.model.CanvasElement
import com.kreativstudio.app.model.KreativProject
import com.kreativstudio.app.model.StrokePoint
import com.kreativstudio.app.model.ToolType
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

class KreativCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var project: KreativProject? = null
        set(value) {
            field = value
            invalidate()
        }
    var activeTool: ToolType = ToolType.PENCIL
        set(value) {
            if (field == value) return
            field = value
            if (value != ToolType.SELECT) clearSelection()
            invalidate()
        }
    var activeColorArgb: Long = 0xFF21182E
    var brushWidth: Float = 10f
    var brushOpacity: Float = 1f
    var stabilization: Float = .25f
    var symmetryEnabled: Boolean = false
    var rulerAngle: Int? = null
    var perspectiveGridEnabled: Boolean = false
    var palmRejectionEnabled: Boolean = true
    var shapeSnapEnabled: Boolean = true
    var replayProgress: Float = 1f
    var onElementsFinished: (List<CanvasElement>) -> Unit = {}
    var onEraseGesture: (List<StrokePoint>, Float) -> Unit = { _, _ -> }
    var onFillRequested: (StrokePoint) -> Unit = {}
    var onTextPlacementRequested: (StrokePoint) -> Unit = {}
    var onElementTransformed: (CanvasElement) -> Unit = {}
    var onInputStatus: (String) -> Unit = {}

    private val transform = Matrix()
    private val inverseTransform = Matrix()
    private val pageCorners = FloatArray(8)
    private val pageShadowBounds = RectF()
    private val currentPoints = mutableListOf<StrokePoint>()
    var surround: Int
        get() = outsidePaint.color
        set(value) { outsidePaint.color = value }
    private val outsidePaint = Paint().apply { color = Color.rgb(18, 14, 24) }
    private val pageShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(25, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 132, 96, 190)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(216, 171, 92)
        strokeWidth = 2f
        style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var rotation = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var transforming = false
    private var stylusDown = false
    private var hoverX: Float? = null
    private var hoverY: Float? = null
    private var selectedElementId: String? = null
    private var selectionOriginal: CanvasElement? = null
    private var selectionPreview: CanvasElement? = null
    private var selectionAnchor: StrokePoint? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            transforming = true
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom = (zoom * detector.scaleFactor).coerceIn(.25f, 8f)
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            transforming = false
        }
    })

    init {
        isFocusable = true
        isClickable = true
    }

    fun resetView() {
        zoom = 1f
        panX = 0f
        panY = 0f
        rotation = 0f
        invalidate()
    }

    fun rotateCanvas(deltaDegrees: Float) {
        rotation = (rotation + deltaDegrees) % 360f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), outsidePaint)
        val p = project ?: return
        updateTransform(p)

        pageCorners[0] = 0f
        pageCorners[1] = 0f
        pageCorners[2] = p.widthPx.toFloat()
        pageCorners[3] = 0f
        pageCorners[4] = p.widthPx.toFloat()
        pageCorners[5] = p.heightPx.toFloat()
        pageCorners[6] = 0f
        pageCorners[7] = p.heightPx.toFloat()
        transform.mapPoints(pageCorners)
        pageShadowBounds.set(
            minOf(pageCorners[0], pageCorners[2], pageCorners[4], pageCorners[6]) - 2f,
            minOf(pageCorners[1], pageCorners[3], pageCorners[5], pageCorners[7]) + 8f,
            maxOf(pageCorners[0], pageCorners[2], pageCorners[4], pageCorners[6]) + 2f,
            maxOf(pageCorners[1], pageCorners[3], pageCorners[5], pageCorners[7]) + 4f,
        )
        canvas.drawRoundRect(
            pageShadowBounds,
            12f,
            12f,
            pageShadow,
        )

        canvas.save()
        canvas.concat(transform)
        canvas.clipRect(0f, 0f, p.widthPx.toFloat(), p.heightPx.toFloat())
        canvas.drawColor(p.backgroundArgb.toInt())
        val count = (p.elements.size * replayProgress.coerceIn(0f, 1f)).toInt()
        val preview = if (currentPoints.isNotEmpty() && activeTool !in setOf(ToolType.SELECT, ToolType.TEXT, ToolType.FILL, ToolType.SMUDGE)) preview(p) else null
        Artwork.layers(canvas, p, count, selectionPreview, preview)
        if (perspectiveGridEnabled) drawPerspectiveGrid(canvas, p)
        if (symmetryEnabled) drawSymmetryGuide(canvas, p)
        rulerAngle?.let { angle ->
            val x = currentPoints.firstOrNull()?.x ?: p.widthPx/2f
            val y = currentPoints.firstOrNull()?.y ?: p.heightPx/2f
            val reach=(p.widthPx+p.heightPx).toFloat()
            canvas.save()
            canvas.rotate(angle.toFloat(),x,y)
            guidePaint.strokeWidth=1.5f/currentScale()
            canvas.drawLine(x-reach,y,x+reach,y,guidePaint)
            for (i in -50..50) {
                val tick=x+i*reach/50f
                canvas.drawLine(tick,y,tick,y+(if(i%5==0) 12f else 6f)/currentScale(),guidePaint)
            }
            guidePaint.strokeWidth=1f
            canvas.restore()
        }
        if (activeTool == ToolType.SELECT) {
            val selected = selectionPreview ?: p.elements.firstOrNull { it.id == selectedElementId }
            if (selected != null && p.layers.any { it.id == selected.layerId && it.isVisible }) drawSelection(canvas, selected)
        }
        canvas.restore()

        drawHoverCursor(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        val toolType = event.getToolType(0)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val isPalmCancellation = Build.VERSION.SDK_INT >= 33 &&
            event.flags and MotionEvent.FLAG_CANCELED != 0
        if (palmRejectionEnabled && isPalmCancellation) {
            currentPoints.clear()
            selectionOriginal = null
            selectionPreview = null
            selectionAnchor = null
            stylusDown = false
            parent?.requestDisallowInterceptTouchEvent(false)
            invalidate()
            return true
        }
        if (palmRejectionEnabled && stylusDown && !isStylus) return true

        if (event.pointerCount >= 2) {
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    transforming = true
                    currentPoints.clear()
                    lastTouchX = averageX(event)
                    lastTouchY = averageY(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = averageX(event)
                    val y = averageY(event)
                    panX += x - lastTouchX
                    panY += y - lastTouchY
                    lastTouchX = x
                    lastTouchY = y
                    invalidate()
                }
                MotionEvent.ACTION_POINTER_UP -> transforming = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> transforming = false
            }
            return true
        }

        if (transforming || scaleDetector.isInProgress) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                transforming = false
                clearSelection()
                stylusDown = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stylusDown = isStylus
                parent?.requestDisallowInterceptTouchEvent(true)
                requestFocus()
                currentPoints.clear()
                if (activeTool == ToolType.FILL) {
                    // Wait for lift so a pinch cannot fill the canvas.
                    return true
                }
                if (activeTool == ToolType.SELECT) {
                    beginSelection(event)
                    onInputStatus(
                        if (selectedElementId == null) "Select / Move • no object here"
                        else "Select / Move • selected • drag to move",
                    )
                    invalidate()
                    return true
                }
                addMotionPoint(event, 0)
                onInputStatus(
                    if (isStylus) "Active pen • pressure ${"%.2f".format(event.pressure)}"
                    else "Touch precision mode"
                )
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeTool == ToolType.FILL) return true
                if (activeTool == ToolType.SELECT) {
                    updateSelection(event)
                } else {
                    for (h in 0 until event.historySize) addHistoricalPoint(event, h)
                    addMotionPoint(event, 0)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (activeTool == ToolType.FILL) {
                    onFillRequested(eventCanvasPoint(event))
                } else if (activeTool == ToolType.SELECT) {
                    finishSelection(event)
                } else {
                    addMotionPoint(event, 0)
                    finishElement()
                }
                stylusDown = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                currentPoints.clear()
                selectionOriginal = null
                selectionPreview = null
                selectionAnchor = null
                stylusDown = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    hoverX = event.x
                    hoverY = event.y
                    onInputStatus("S Pen hover • tilt ${"%.0f".format(Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT).toDouble()))}°")
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    hoverX = null
                    hoverY = null
                }
            }
            invalidate()
            return true
        }
        return super.onHoverEvent(event)
    }

    private fun addHistoricalPoint(event: MotionEvent, historyIndex: Int) {
        val screen = floatArrayOf(event.getHistoricalX(0, historyIndex), event.getHistoricalY(0, historyIndex))
        inverseTransform.mapPoints(screen)
        addPoint(
            screen[0],
            screen[1],
            event.getHistoricalPressure(0, historyIndex),
            event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, historyIndex),
            event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, 0, historyIndex),
            event.getHistoricalEventTime(historyIndex),
        )
    }

    private fun addMotionPoint(event: MotionEvent, pointerIndex: Int) {
        val screen = floatArrayOf(event.getX(pointerIndex), event.getY(pointerIndex))
        inverseTransform.mapPoints(screen)
        addPoint(
            screen[0],
            screen[1],
            event.getPressure(pointerIndex).coerceAtLeast(.08f),
            event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex),
            event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex),
            event.eventTime,
        )
    }

    private fun addPoint(
        rawX: Float,
        rawY: Float,
        pressure: Float,
        tilt: Float,
        orientation: Float,
        time: Long,
    ) {
        val p = project ?: return
        val x = rawX.coerceIn(0f, p.widthPx.toFloat())
        val y = rawY.coerceIn(0f, p.heightPx.toFloat())
        val last = currentPoints.lastOrNull()
        val smooth = (1f - stabilization.coerceIn(0f, .95f) * .82f).coerceAtLeast(.08f)
        val sx = if (last == null || isShapeTool(activeTool)) x else last.x + (x - last.x) * smooth
        val sy = if (last == null || isShapeTool(activeTool)) y else last.y + (y - last.y) * smooth
        val anchor=currentPoints.firstOrNull()
        val radians=rulerAngle?.let { Math.toRadians(it.toDouble()) }
        val constrain=anchor!=null && radians!=null && activeTool !in setOf(ToolType.TEXT,ToolType.FILL) &&
            (!isShapeTool(activeTool) || activeTool == ToolType.LINE)
        val u=cos(radians ?: 0.0).toFloat()
        val v=sin(radians ?: 0.0).toFloat()
        val distance=if(anchor==null) 0f else (sx-anchor.x)*u+(sy-anchor.y)*v
        val point = StrokePoint(
            x = if(constrain) requireNotNull(anchor).x+distance*u else sx,
            y = if(constrain) requireNotNull(anchor).y+distance*v else sy,
            pressure = pressure.coerceIn(.08f, 1.5f),
            tilt = tilt,
            orientation = orientation,
            timeMillis = time,
        )
        if (isShapeTool(activeTool) && currentPoints.isNotEmpty()) {
            if (currentPoints.size == 1) currentPoints.add(point) else currentPoints[currentPoints.lastIndex] = point
        } else if (last == null || hypot((point.x - last.x).toDouble(), (point.y - last.y).toDouble()) >= .5) {
            currentPoints.add(point)
        }
    }

    private fun finishElement() {
        val p = project ?: return
        if (currentPoints.isEmpty()) return
        val points = if (isShapeTool(activeTool)) snappedShapePoints(currentPoints) else currentPoints.toList()
        if (activeTool == ToolType.ERASER) {
            onEraseGesture(points, brushWidth)
            currentPoints.clear()
            invalidate()
            return
        }
        if (activeTool == ToolType.TEXT) {
            onTextPlacementRequested(currentPoints.last())
            currentPoints.clear()
            invalidate()
            return
        }
        if (activeTool == ToolType.SELECT) {
            currentPoints.clear()
            invalidate()
            return
        }
        val element = CanvasElement(
            id = UUID.randomUUID().toString(),
            layerId = p.activeLayerId,
            tool = activeTool,
            points = points,
            colorArgb = activeColorArgb,
            width = brushWidth,
            opacity = brushOpacity,
            stabilization = stabilization,
        )
        val results = mutableListOf(element)
        if (symmetryEnabled && activeTool !in setOf(ToolType.FILL, ToolType.SELECT, ToolType.TEXT)) {
            val mirrored = element.copy(
                id = UUID.randomUUID().toString(),
                points = element.points.map { it.copy(x = p.widthPx - it.x) },
            )
            results += mirrored
        }
        onElementsFinished(results)
        currentPoints.clear()
        invalidate()
    }

    private fun beginSelection(event: MotionEvent) {
        val point = eventCanvasPoint(event)
        val hit = findElementAt(point)
        selectedElementId = hit?.id
        selectionOriginal = hit
        selectionPreview = hit
        selectionAnchor = point
    }

    private fun updateSelection(event: MotionEvent) {
        val original = selectionOriginal ?: return
        val anchor = selectionAnchor ?: return
        val point = eventCanvasPoint(event)
        val dx = point.x - anchor.x
        val dy = point.y - anchor.y
        selectionPreview = original.copy(points = original.points.map { it.copy(x = it.x + dx, y = it.y + dy) })
    }

    private fun finishSelection(event: MotionEvent) {
        updateSelection(event)
        val original = selectionOriginal
        val updated = selectionPreview
        val moved = original != null && updated != null && updated.points != original.points
        if (moved && updated != null) {
            onElementTransformed(updated)
        }
        onInputStatus(
            when {
                updated == null -> "Select / Move • tap a visible, unlocked object"
                moved -> "Select / Move • object moved"
                else -> "Select / Move • object selected • drag to move"
            },
        )
        selectionOriginal = null
        selectionAnchor = null
        selectionPreview = null
        invalidate()
    }

    private fun clearSelection() {
        selectedElementId = null
        selectionOriginal = null
        selectionPreview = null
        selectionAnchor = null
    }

    private fun eventCanvasPoint(event: MotionEvent): StrokePoint {
        val screen = floatArrayOf(event.x, event.y)
        inverseTransform.mapPoints(screen)
        val p = project
        return StrokePoint(
            x = if (p == null) screen[0] else screen[0].coerceIn(0f, p.widthPx.toFloat()),
            y = if (p == null) screen[1] else screen[1].coerceIn(0f, p.heightPx.toFloat()),
            pressure = event.pressure.coerceAtLeast(.08f),
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
            timeMillis = event.eventTime,
        )
    }

    private fun findElementAt(point: StrokePoint): CanvasElement? {
        val p = project ?: return null
        val layers = p.layers.asReversed().filter { it.isVisible && !it.isLocked }
        val padding = (38f / currentScale()).coerceAtLeast(8f)
        return layers.firstNotNullOfOrNull { layer -> p.elements.asReversed().firstOrNull { element ->
            element.layerId == layer.id && element.tool != ToolType.ERASER && elementBounds(element).apply { inset(-padding, -padding) }.contains(point.x, point.y)
        } }
    }

    private fun elementBounds(element: CanvasElement): RectF {
        if (element.points.isEmpty()) return RectF()
        if (element.tool == ToolType.TEXT) {
            val anchor = element.points.first()
            val size = element.width.coerceAtLeast(12f)
            val lines = (element.text ?: "").lines().ifEmpty { listOf("") }
            val widest = lines.maxOfOrNull { it.length } ?: 1
            return RectF(
                anchor.x,
                anchor.y - size,
                anchor.x + widest.coerceAtLeast(1) * size * .62f,
                anchor.y + (lines.size - 1) * size * 1.25f + size * .3f,
            )
        }
        val xs = element.points.map { it.x }
        val ys = element.points.map { it.y }
        val half = (element.width / 2f).coerceAtLeast(3f)
        return RectF(
            (xs.minOrNull() ?: 0f) - half,
            (ys.minOrNull() ?: 0f) - half,
            (xs.maxOrNull() ?: 0f) + half,
            (ys.maxOrNull() ?: 0f) + half,
        )
    }

    private fun drawSelection(canvas: Canvas, element: CanvasElement) {
        val bounds = elementBounds(element)
        val inset = (12f / currentScale()).coerceAtLeast(3f)
        bounds.inset(-inset, -inset)
        selectionPaint.strokeWidth = (2f / currentScale()).coerceAtLeast(.6f)
        selectionPaint.pathEffect = android.graphics.DashPathEffect(
            floatArrayOf(12f / currentScale(), 8f / currentScale()),
            0f,
        )
        canvas.drawRect(bounds, selectionPaint)
        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(216, 171, 92)
            style = Paint.Style.FILL
        }
        val radius = (6f / currentScale()).coerceAtLeast(2f)
        canvas.drawCircle(bounds.left, bounds.top, radius, handlePaint)
        canvas.drawCircle(bounds.right, bounds.top, radius, handlePaint)
        canvas.drawCircle(bounds.left, bounds.bottom, radius, handlePaint)
        canvas.drawCircle(bounds.right, bounds.bottom, radius, handlePaint)
    }

    private fun snappedShapePoints(source: List<StrokePoint>): List<StrokePoint> {
        if (source.size < 2 || (rulerAngle != null && activeTool == ToolType.LINE) || !shapeSnapEnabled || activeTool !in setOf(ToolType.LINE, ToolType.ARROW)) return source
        val a = source.first()
        val b = source.last()
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val step = PI / 12.0
        val angle = round(atan2(dy.toDouble(), dx.toDouble()) / step) * step
        return listOf(a, b.copy(x = a.x + cos(angle).toFloat() * length, y = a.y + sin(angle).toFloat() * length))
    }

    private fun preview(p: KreativProject) = CanvasElement(
            layerId = p.activeLayerId,
            tool = activeTool,
            points = if (isShapeTool(activeTool)) snappedShapePoints(currentPoints) else currentPoints,
            colorArgb = activeColorArgb,
            width = brushWidth,
            opacity = brushOpacity,
            stabilization = stabilization,
        )


    private fun drawPerspectiveGrid(canvas: Canvas, p: KreativProject) {
        val horizon = p.heightPx * .42f
        guidePaint.strokeWidth = (1f / currentScale()).coerceAtLeast(.3f)
        canvas.drawLine(0f, horizon, p.widthPx.toFloat(), horizon, guidePaint)
        val leftVp = p.widthPx * .12f
        val rightVp = p.widthPx * .88f
        for (i in 0..12) {
            val x = p.widthPx * i / 12f
            canvas.drawLine(leftVp, horizon, x, p.heightPx.toFloat(), guidePaint)
            canvas.drawLine(rightVp, horizon, x, p.heightPx.toFloat(), guidePaint)
        }
        for (i in 1..8) {
            val t = i / 9f
            val y = horizon + (p.heightPx - horizon) * t * t
            canvas.drawLine(0f, y, p.widthPx.toFloat(), y, guidePaint)
        }
    }

    private fun drawSymmetryGuide(canvas: Canvas, p: KreativProject) {
        guidePaint.strokeWidth = (1.5f / currentScale()).coerceAtLeast(.4f)
        canvas.drawLine(p.widthPx / 2f, 0f, p.widthPx / 2f, p.heightPx.toFloat(), guidePaint)
    }

    private fun drawHoverCursor(canvas: Canvas) {
        val x = hoverX ?: return
        val y = hoverY ?: return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f
            alpha = 210
        }
        val radius = (brushWidth * currentScale() / 2f).coerceIn(4f, 100f)
        canvas.drawCircle(x, y, radius, p)
        p.color = Color.BLACK
        p.alpha = 130
        p.strokeWidth = 1f
        canvas.drawCircle(x, y, radius + 2f, p)
    }

    private fun updateTransform(p: KreativProject) {
        val scale = currentScale()
        transform.reset()
        transform.postTranslate(-p.widthPx / 2f, -p.heightPx / 2f)
        transform.postScale(scale, scale)
        transform.postRotate(rotation)
        transform.postTranslate(width / 2f + panX, height / 2f + panY)
        transform.invert(inverseTransform)
    }

    private fun currentScale(): Float {
        val p = project ?: return 1f
        val base = min(
            width.toFloat() / p.widthPx.coerceAtLeast(1),
            height.toFloat() / p.heightPx.coerceAtLeast(1),
        )
        return base * zoom
    }

    private fun normalizedRect(a: StrokePoint, b: StrokePoint) = RectF(
        minOf(a.x, b.x),
        minOf(a.y, b.y),
        maxOf(a.x, b.x),
        maxOf(a.y, b.y),
    )

    private fun isShapeTool(tool: ToolType) = tool in setOf(
        ToolType.LINE,
        ToolType.RECTANGLE,
        ToolType.ELLIPSE,
        ToolType.TRIANGLE,
        ToolType.POLYGON,
        ToolType.STAR,
        ToolType.ARC,
        ToolType.ARROW,
    )

    private fun averageX(event: MotionEvent): Float = (0 until event.pointerCount).map { event.getX(it) }.average().toFloat()
    private fun averageY(event: MotionEvent): Float = (0 until event.pointerCount).map { event.getY(it) }.average().toFloat()
}
