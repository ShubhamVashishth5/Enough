package app.minimise.appwidgets.data

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt
import timber.log.Timber

/**
 * A widget on the sheet. Holding it calls [onLongPress], whether or not the widget's own buttons took the
 * touch, and then the rest of that touch goes nowhere, so a long-press never also taps the widget.
 */
class WidgetHostView(context: Context) : AppWidgetHostView(context) {
    var onLongPress: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private var reported: Pair<Int, Int>? = null

    private val longPress = Runnable {
        val callback = onLongPress ?: return@Runnable
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // The widget's own views had the touch: take it from them, so they don't treat the lift as a tap.
        cancelChildTouches()
        callback()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        track(event)
        return longPressed
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        track(event)
        // Nothing in the widget took the press: keep it here, to see whether it becomes a long-press.
        return longPressed || event.actionMasked == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    /** A list inside the widget has started to scroll: that's not a long-press. */
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) removeCallbacks(longPress)
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    private fun track(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressed = false
                downX = event.x
                downY = event.y
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
        }
    }

    private fun cancelChildTouches() {
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        for (i in 0 until childCount) getChildAt(i).dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    /**
     * Tells the widget's app the size it's drawn at, in dp, so it can lay itself out for it. Only when
     * the size changes: each report wakes the app.
     */
    fun reportSize(widthDp: Float, heightDp: Float) {
        val size = widthDp.roundToInt() to heightDp.roundToInt()
        if (size == reported || size.first <= 0 || size.second <= 0) return
        reported = size
        val (width, height) = size
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                updateAppWidgetSize(Bundle(), listOf(SizeF(width.toFloat(), height.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                updateAppWidgetSize(null, width, height, width, height)
            }
        }.onFailure { Timber.w(it, "Couldn't tell widget %d its size", appWidgetId) }
    }
}
