package com.universalprint.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.hypot

/**
 * Crop interaction ported from UniversalPrinter's CropEditor:
 * drag inside the frame to move it, drag a corner to resize it,
 * or start a new free-ratio selection outside the current frame.
 * All crop coordinates remain normalized to the source bitmap.
 */
class CropSelectionView(context: Context, private val bitmap: Bitmap) : View(context) {
    private val imageBounds = RectF()
    private val crop = RectF(0f, 0f, 1f, 1f)
    private val startCrop = RectF(crop)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF315D91.toInt() }
    private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val handleRadius = 6f * resources.displayMetrics.density
    private val hitRadius = 48f * resources.displayMetrics.density
    private val minSide = 0.04f
    private var gesture = Gesture.MOVE
    private var downX = 0f
    private var downY = 0f

    private enum class Gesture { MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, NEW }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(35, 40, 48))
        if (bitmap.isRecycled || width <= 0 || height <= 0) return
        val scale = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        imageBounds.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        canvas.drawBitmap(bitmap, null, imageBounds, imagePaint)

        val frame = normalizedToView(crop)
        canvas.save()
        canvas.clipRect(imageBounds)
        canvas.drawRect(imageBounds.left, imageBounds.top, imageBounds.right, frame.top, shadePaint)
        canvas.drawRect(imageBounds.left, frame.bottom, imageBounds.right, imageBounds.bottom, shadePaint)
        canvas.drawRect(imageBounds.left, frame.top, frame.left, frame.bottom, shadePaint)
        canvas.drawRect(frame.right, frame.top, imageBounds.right, frame.bottom, shadePaint)
        canvas.drawRect(frame, borderPaint)
        drawHandle(canvas, frame.left, frame.top)
        drawHandle(canvas, frame.right, frame.top)
        drawHandle(canvas, frame.left, frame.bottom)
        drawHandle(canvas, frame.right, frame.bottom)
        canvas.restore()
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float) {
        canvas.drawCircle(x, y, handleRadius, handleFill)
        canvas.drawCircle(x, y, handleRadius, handleStroke)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!imageBounds.contains(event.x, event.y)) return false
                downX = event.x.coerceIn(imageBounds.left, imageBounds.right)
                downY = event.y.coerceIn(imageBounds.top, imageBounds.bottom)
                val frame = normalizedToView(crop)
                gesture = chooseGesture(downX, downY, frame)
                startCrop.set(crop)
                if (gesture == Gesture.NEW) {
                    val p = viewToNormalized(downX, downY)
                    crop.set(p.x, p.y, min(1f, p.x + 0.05f), min(1f, p.y + 0.05f))
                    startCrop.set(crop)
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture == Gesture.MOVE || gesture == Gesture.NEW ||
                    gesture == Gesture.TOP_LEFT || gesture == Gesture.TOP_RIGHT ||
                    gesture == Gesture.BOTTOM_LEFT || gesture == Gesture.BOTTOM_RIGHT) {
                    updateCrop(event.x, event.y)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                updateCrop(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                crop.set(startCrop)
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return true
    }

    private fun chooseGesture(x: Float, y: Float, frame: RectF): Gesture {
        val corners = listOf(
            Gesture.TOP_LEFT to PointF(frame.left, frame.top),
            Gesture.TOP_RIGHT to PointF(frame.right, frame.top),
            Gesture.BOTTOM_LEFT to PointF(frame.left, frame.bottom),
            Gesture.BOTTOM_RIGHT to PointF(frame.right, frame.bottom)
        )
        val nearest = corners.minByOrNull { (_, point) -> hypot(point.x - x, point.y - y) }
        if (nearest != null && hypot(nearest.second.x - x, nearest.second.y - y) < hitRadius)
            return nearest.first
        // The default frame covers the whole image. In that initial state,
        // a drag anywhere starts a fresh selection instead of trying to move
        // the full-image frame (which cannot move).
        val isFullImage = crop.left <= 0.001f && crop.top <= 0.001f &&
            crop.right >= 0.999f && crop.bottom >= 0.999f
        return if (isFullImage || !frame.contains(x, y)) Gesture.NEW else Gesture.MOVE
    }

    private fun updateCrop(rawX: Float, rawY: Float) {
        if (imageBounds.width() <= 0f || imageBounds.height() <= 0f) return
        val point = viewToNormalized(
            rawX.coerceIn(imageBounds.left, imageBounds.right),
            rawY.coerceIn(imageBounds.top, imageBounds.bottom)
        )
        val dx = (rawX - downX) / imageBounds.width()
        val dy = (rawY - downY) / imageBounds.height()
        val r = startCrop
        when (gesture) {
            Gesture.MOVE -> {
                val left = (r.left + dx).coerceIn(0f, 1f - r.width())
                val top = (r.top + dy).coerceIn(0f, 1f - r.height())
                crop.set(left, top, left + r.width(), top + r.height())
            }
            Gesture.TOP_LEFT -> crop.set(
                (r.left + dx).coerceIn(0f, r.right - minSide),
                (r.top + dy).coerceIn(0f, r.bottom - minSide), r.right, r.bottom
            )
            Gesture.TOP_RIGHT -> crop.set(
                r.left, (r.top + dy).coerceIn(0f, r.bottom - minSide),
                (r.right + dx).coerceIn(r.left + minSide, 1f), r.bottom
            )
            Gesture.BOTTOM_LEFT -> crop.set(
                (r.left + dx).coerceIn(0f, r.right - minSide), r.top,
                r.right, (r.bottom + dy).coerceIn(r.top + minSide, 1f)
            )
            Gesture.BOTTOM_RIGHT -> crop.set(
                r.left, r.top,
                (r.right + dx).coerceIn(r.left + minSide, 1f),
                (r.bottom + dy).coerceIn(r.top + minSide, 1f)
            )
            Gesture.NEW -> crop.set(
                min(viewToNormalized(downX, downY).x, point.x),
                min(viewToNormalized(downX, downY).y, point.y),
                max(viewToNormalized(downX, downY).x, point.x),
                max(viewToNormalized(downX, downY).y, point.y)
            )
        }
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun getNormalizedCrop(): RectF {
        val safe = RectF(crop)
        if (safe.width() < 0.03f || safe.height() < 0.03f) return RectF(0f, 0f, 1f, 1f)
        return safe
    }

    private fun normalizedToView(rect: RectF) = RectF(
        imageBounds.left + rect.left * imageBounds.width(),
        imageBounds.top + rect.top * imageBounds.height(),
        imageBounds.left + rect.right * imageBounds.width(),
        imageBounds.top + rect.bottom * imageBounds.height()
    )

    private fun viewToNormalized(x: Float, y: Float): PointF = PointF(
        ((x - imageBounds.left) / imageBounds.width()).coerceIn(0f, 1f),
        ((y - imageBounds.top) / imageBounds.height()).coerceIn(0f, 1f)
    )
}
