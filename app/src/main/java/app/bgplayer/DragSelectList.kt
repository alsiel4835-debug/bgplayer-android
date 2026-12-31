package app.bgplayer

import android.annotation.SuppressLint
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ListView
import kotlin.math.abs

/**
 * なぞってまとめて選べる一覧。
 * 左のチェック欄を上下になぞるか、行を長押ししてそのまま動かすと、通ったところが全部選ばれる。
 * 指を上下の端に持っていくと、一覧が自動で流れて続きも選べる。それ以外の場所は、ふつうのスクロール。
 */
@SuppressLint("ViewConstructor")
class DragSelectList(context: Context, private val zone: Int) : ListView(context) {
    /** なぞり始めた行 */
    var onBegin: (Int) -> Unit = {}
    /** なぞった範囲が変わった（始めの行、いまの行） */
    var onRange: (Int, Int) -> Unit = { _, _ -> }

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var armed = -1
    private var start = -1
    private var now = -1
    private var x0 = 0f
    private var y0 = 0f
    private var y = 0f
    private var down: MotionEvent? = null

    private val scroller = object : Runnable {
        override fun run() {
            if (start < 0) return
            val edge = minOf(72f * density, height / 4f)
            val by = when {
                y < edge -> -(edge - y) / edge
                y > height - edge -> (y - (height - edge)) / edge
                else -> 0f
            }.coerceIn(-1f, 1f)
            if (by != 0f) {
                scrollListBy((by * 16f * density).toInt())
                update()
            }
            postOnAnimation(this)
        }
    }

    /** pos の行から、まとめて選び始める（長押しからも呼ぶ） */
    fun begin(pos: Int) {
        if (start >= 0 || pos < 0) return
        // 一覧のほうの操作（押しかけ・スクロール）は取り消す
        down?.let {
            val c = MotionEvent.obtain(it).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(c)
            c.recycle()
        }
        armed = -1
        start = pos
        now = pos
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onBegin(pos)
        onRange(pos, pos)
        postOnAnimation(scroller)
    }

    private fun update() {
        val p = at(y)
        if (p >= 0 && p != now) {
            now = p
            onRange(start, p)
        }
    }

    private fun at(py: Float): Int {
        if (childCount == 0) return -1
        if (py <= getChildAt(0).top) return firstVisiblePosition
        if (py >= getChildAt(childCount - 1).bottom) return lastVisiblePosition
        return pointToPosition(width / 2, py.toInt().coerceIn(0, height - 1))
    }

    private fun stop() {
        start = -1
        armed = -1
        removeCallbacks(scroller)
        down?.recycle()
        down = null
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stop()
                down = MotionEvent.obtain(e)
                x0 = e.x
                y0 = e.y
                y = e.y
                armed = if (e.x < zone) pointToPosition(e.x.toInt(), e.y.toInt()) else -1
            }
            MotionEvent.ACTION_MOVE -> {
                y = e.y
                if (start < 0 && armed >= 0 && abs(e.y - y0) >= slop * 0.7f && abs(e.y - y0) > abs(e.x - x0)) begin(armed)
                if (start >= 0) {
                    update()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = start >= 0
                stop()
                if (was) return true
            }
        }
        return start >= 0 || super.dispatchTouchEvent(e)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
