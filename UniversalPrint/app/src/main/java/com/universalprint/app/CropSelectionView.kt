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
 * Crop selector based on the stable 0.18.1 drag-selection behavior.
 *
 * A drag on the image creates a new free-ratio selection. Once a selection
 * exists, its four corner handles can be dragged independently to resize it.
 * The returned rectangle is always normalized to the oriented source bitmap,
 * so preview and print rendering use exactly the same source coordinates.
 */
class CropSelectionView(context: Context, private val bitmap: Bitmap) : View(context) {
    private val imageBounds = RectF()
    private val crop = RectF(0f, 0f, 1f, 1f)
    private val startCrop = RectF(crop)
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var activeCorner = Corner.NONE

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2878B8.toInt()
        style = Paint.Style.FILL
    }
    private val handleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }

    private val handleRadius = 6f * resources.displayMetrics.density
    private val handleHitRadius = 24f * resources.displayMetrics.density
    private val minimumCropSide = 0.03f

    private enum class Corner { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(35, 40, 48))
        if (bitmap.isRecycled || width <= 0 || height <= 0) return

        val scale = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val imageWidth = bitmap.width * scale
        val imageHeight = bitmap.height * scale
        imageBounds.set(
            (width - imageWidth) / 2f,
            (height - imageHeight) / 2f,
            (width + imageWidth) / 2f,
            (height + imageHeight) / 2f
        )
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
        canvas.drawCircle(x, y, handleRadius, handleFillPaint)
        canvas.drawCircle(x, y, handleRadius, handleBorderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (bitmap.isRecycled || !imageBounds.contains(event.x, event.y)) return false

                dragStartX = event.x.coerceIn(imageBounds.left, imageBounds.right)
                dragStartY = event.y.coerceIn(imageBounds.top, imageBounds.bottom)
                startCrop.set(crop)
                activeCorner = findCorner(dragStartX, dragStartY, normalizedToView(crop))

                // Match 0.18.1: touching outside a corner handle starts a
                // fresh selection from the finger-down point.
                if (activeCorner == Corner.NONE) {
                    val start = viewToNormalized(dragStartX, dragStartY)
                    crop.set(start.x, start.y, start.x, start.y)
                    startCrop.set(crop)
                }

                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (imageBounds.width() <= 0f || imageBounds.height() <= 0f) return true
                updateSelection(
                    event.x.coerceIn(imageBounds.left, imageBounds.right),
                    event.y.coerceIn(imageBounds.top, imageBounds.bottom)
                )
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                crop.set(startCrop)
                activeCorner = Corner.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return true
    }

    private fun findCorner(x: Float, y: Float, frame: RectF): Corner {
        val candidates = listOf(
            Corner.TOP_LEFT to PointF(frame.left, frame.top),
            Corner.TOP_RIGHT to PointF(frame.right, frame.top),
            Corner.BOTTOM_LEFT to PointF(frame.left, frame.bottom),
            Corner.BOTTOM_RIGHT to PointF(frame.right, frame.bottom)
        )
        val nearest = candidates.minByOrNull { (_, point) -> hypot(point.x - x, point.y - y) }
        return if (nearest != null &&
            hypot(nearest.second.x - x, nearest.second.y - y) <= handleHitRadius
        ) nearest.first else Corner.NONE
    }

    private fun updateSelection(rawX: Float, rawY: Float) {
        val point = viewToNormalized(rawX, rawY)
        if (activeCorner == Corner.NONE) {
            val start = viewToNormalized(dragStartX, dragStartY)
            crop.set(
                min(start.x, point.x),
                min(start.y, point.y),
                max(start.x, point.x),
                max(start.y, point.y)
            )
        } else {
            val minX = minimumCropSide.coerceAtMost(startCrop.width())
            val minY = minimumCropSide.coerceAtMost(startCrop.height())
            when (activeCorner) {
                Corner.TOP_LEFT -> crop.set(
                    point.x.coerceIn(0f, startCrop.right - minX),
                    point.y.coerceIn(0f, startCrop.bottom - minY),
                    startCrop.right,
                    startCrop.bottom
                )
                Corner.TOP_RIGHT -> crop.set(
                    startCrop.left,
                    point.y.coerceIn(0f, startCrop.bottom - minY),
                    point.x.coerceIn(startCrop.left + minX, 1f),
                    startCrop.bottom
                )
                Corner.BOTTOM_LEFT -> crop.set(
                    point.x.coerceIn(0f, startCrop.right - minX),
                    startCrop.top,
                    startCrop.right,
                    point.y.coerceIn(startCrop.top + minY, 1f)
                )
                Corner.BOTTOM_RIGHT -> crop.set(
                    startCrop.left,
                    startCrop.top,
                    point.x.coerceIn(startCrop.left + minX, 1f),
                    point.y.coerceIn(startCrop.top + minY, 1f)
                )
                Corner.NONE -> Unit
            }
        }
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun getNormalizedCrop(): RectF {
        val safe = RectF(crop)
        if (safe.width() < minimumCropSide || safe.height() < minimumCropSide) {
            return RectF(0f, 0f, 1f, 1f)
        }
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
