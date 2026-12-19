package com.universalprint.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Simple touch crop selector; returned coordinates are normalized to the source bitmap. */
class CropSelectionView(context: Context, private val bitmap: Bitmap) : View(context) {
    private val imageBounds = RectF()
    private val crop = RectF(0.05f, 0.05f, 0.95f, 0.95f)
    private var dragStartX = 0f
    private var dragStartY = 0f
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(35, 40, 48))
        val scale = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        imageBounds.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        canvas.drawBitmap(bitmap, null, imageBounds, imagePaint)
        val selected = normalizedToView(crop)
        canvas.save()
        canvas.clipRect(imageBounds)
        canvas.drawRect(imageBounds.left, imageBounds.top, imageBounds.right, selected.top, shadePaint)
        canvas.drawRect(imageBounds.left, selected.bottom, imageBounds.right, imageBounds.bottom, shadePaint)
        canvas.drawRect(imageBounds.left, selected.top, selected.left, selected.bottom, shadePaint)
        canvas.drawRect(selected.right, selected.top, imageBounds.right, selected.bottom, shadePaint)
        canvas.drawRect(selected, borderPaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!imageBounds.contains(event.x, event.y)) return false
                dragStartX = event.x.coerceIn(imageBounds.left, imageBounds.right)
                dragStartY = event.y.coerceIn(imageBounds.top, imageBounds.bottom)
                val start = viewToNormalized(dragStartX, dragStartY)\n                crop.set(start.x, start.y, start.x, start.y)
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val x = event.x.coerceIn(imageBounds.left, imageBounds.right)
                val y = event.y.coerceIn(imageBounds.top, imageBounds.bottom)
                val start = viewToNormalized(dragStartX, dragStartY)
                val end = viewToNormalized(x, y)
                crop.set(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y))
                invalidate()
                return true
            }
        }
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

    private fun viewToNormalized(x: Float, y: Float): android.graphics.PointF =
        android.graphics.PointF(
            ((x - imageBounds.left) / imageBounds.width()).coerceIn(0f, 1f),
            ((y - imageBounds.top) / imageBounds.height()).coerceIn(0f, 1f)
        )
}
