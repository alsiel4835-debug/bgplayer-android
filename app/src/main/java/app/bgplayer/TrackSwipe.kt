package app.bgplayer

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * 再生中の絵を左右に動かして曲を送る。
 * となりの曲の絵（page）を横に並べ、指を動かしている間からいっしょに動かす。離すと、その勢いのまま収まる。
 * 向きは 1＝次の曲（左へ動かす）、-1＝前の曲（右へ動かす）。
 */
class TrackSwipe(
    private val v: View,
    /** となりの曲の絵。まだ読み込めていなければ null（そのときは、消えてから出る動きになる） */
    private val page: (Int) -> View?,
    private val enabled: () -> Boolean,
    /** 絵が収まった瞬間に呼ぶ。ここで絵を差し替えて曲を送る */
    private val commit: (Int) -> Unit
) : View.OnTouchListener {
    private val density = v.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(v.context).scaledTouchSlop
    private var pos = 0f
    private var x0 = 0f
    private var y0 = 0f
    private var base = 0f
    private var drag = false
    private var dead = false // 縦に動かし始めたときは、指を離すまで曲送りにしない
    private var speed: VelocityTracker? = null
    private var anim: ValueAnimator? = null
    private var settling = 0 // 曲を送る動きの途中なら、その向き
    private val pages = HashMap<Int, View>()

    private fun span(dir: Int): Float {
        val w = pages[dir]?.width ?: v.width
        return ((v.width + w) / 2f + 20f * density).coerceAtLeast(1f)
    }

    private fun move(p: Float) {
        val dir = if (p < 0) 1 else -1
        if (p != 0f && pages[dir] == null) {
            page(dir)?.let {
                (v.parent as? ViewGroup)?.overlay?.add(it)
                pages[dir] = it
            }
        }
        val d = span(dir)
        pos = p.coerceIn(-d, d)
        val f = abs(pos) / d
        v.translationX = pos
        v.alpha = 1f - f * f
        for ((k, g) in pages) {
            if (k == dir && pos != 0f) {
                g.translationX = pos + k * d
                g.alpha = 0.35f + 0.65f * f
            } else g.alpha = 0f
        }
    }

    private fun reset() {
        val o = (v.parent as? ViewGroup)?.overlay
        for (g in pages.values) o?.remove(g)
        pages.clear()
        pos = 0f
        v.translationX = 0f
        v.alpha = 1f
    }

    /** 指を離したあと：to まで動かす。dir が 0 なら元の位置に戻るだけ */
    private fun settle(to: Float, dir: Int, velocity: Float) {
        settling = dir
        val left = abs(to - pos)
        // 指の速さにつなげる（速く払うほど短い）
        val ms = if (abs(velocity) > 1f) (left / abs(velocity) * 1000f * 1.8f).toLong() else 260L
        anim = ValueAnimator.ofFloat(pos, to).apply {
            duration = ms.coerceIn(140L, 280L)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { move(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var stopped = false
                override fun onAnimationCancel(animation: Animator) { stopped = true }
                override fun onAnimationEnd(animation: Animator) {
                    anim = null
                    settling = 0
                    if (stopped) return
                    val ready = pages[dir] != null
                    if (dir != 0) commit(dir)
                    reset()
                    if (dir != 0 && !ready) {
                        v.alpha = 0f
                        v.animate().alpha(1f).setStartDelay(80).setDuration(200).start()
                    }
                }
            })
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 送っている途中でまた触ったら、すぐ収めて次の操作を受ける（続けて何曲も送れる）
                if (settling != 0) anim?.end()
                x0 = e.rawX
                y0 = e.rawY
                drag = false
                dead = false
                speed?.recycle()
                speed = VelocityTracker.obtain()
                track(e)
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                track(e)
                val dx = e.rawX - x0
                val dy = e.rawY - y0
                if (!drag && !dead) {
                    if (abs(dx) > slop && abs(dx) > abs(dy)) {
                        if (!enabled()) dead = true else {
                            drag = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            // 押しかけのタップと長押しを取り消す
                            val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                            v.onTouchEvent(c)
                            c.recycle()
                            anim?.cancel()
                            v.animate().cancel()
                            // 動き出しで絵が跳ばないよう、ここを起点にする
                            base = pos
                            x0 = e.rawX
                        }
                    } else if (abs(dy) > slop) dead = true
                }
                if (drag) move(base + e.rawX - x0)
                return drag
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = drag
                drag = false
                val vx = speed?.let { track(e); it.computeCurrentVelocity(1000); it.xVelocity } ?: 0f
                speed?.recycle()
                speed = null
                if (!was) return false
                val dir = if (pos < 0) 1 else -1
                val d = span(dir)
                val fling = 350f * density
                val along = -dir * vx // 動かした向きの速さ（戻す向きならマイナス）
                val go = e.actionMasked == MotionEvent.ACTION_UP && pos != 0f && along > -fling &&
                    (along > fling || abs(pos) > d * 0.28f)
                if (go) settle(-dir * d, dir, vx) else settle(0f, 0, 0f)
                return true
            }
        }
        return drag
    }

    /** 絵そのものが動くので、速さは画面上の位置で測る */
    private fun track(e: MotionEvent) {
        val c = MotionEvent.obtain(e)
        c.setLocation(e.rawX, e.rawY)
        speed?.addMovement(c)
        c.recycle()
    }
}
