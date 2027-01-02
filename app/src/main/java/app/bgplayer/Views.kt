package app.bgplayer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class Icon { PLAY, PAUSE, PREV, NEXT, SHUFFLE, REPEAT, REPEAT_ONE, PLUS, CLOSE, UP, BACK, NOTE, LIST, PLAYLIST, GEAR, SEARCH, CHECK, TIMER, DOWN, HOME }

/** 線で描くアイコン（24×24 の座標で描いて、表示する大きさに合わせて拡大する） */
class IconDrawable(private val icon: Icon, color: Int, thin: Boolean = false) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = if (thin) 1.5f else 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 8f
    }
    private val path = Path()
    /** thin：線だけの細い絵（楽譜の背景の案で使う）。再生の三角だけは塗る */
    private val filled = icon == Icon.PLAY || (!thin && (icon == Icon.PAUSE || icon == Icon.PREV || icon == Icon.NEXT))

    init {
        val p = path
        if (thin && icon == Icon.PAUSE) { p.moveTo(9f, 6f); p.lineTo(9f, 18f); p.moveTo(15f, 6f); p.lineTo(15f, 18f) }
        else if (thin && icon == Icon.PREV) { p.moveTo(18f, 6.5f); p.lineTo(9.5f, 12f); p.lineTo(18f, 17.5f); p.close(); p.moveTo(6f, 6.5f); p.lineTo(6f, 17.5f) }
        else if (thin && icon == Icon.NEXT) { p.moveTo(6f, 6.5f); p.lineTo(14.5f, 12f); p.lineTo(6f, 17.5f); p.close(); p.moveTo(18f, 6.5f); p.lineTo(18f, 17.5f) }
        else when (icon) {
            Icon.PLAY -> { p.moveTo(8f, 5f); p.lineTo(19f, 12f); p.lineTo(8f, 19f); p.close() }
            Icon.PAUSE -> {
                p.addRoundRect(RectF(6f, 5f, 10f, 19f), 1f, 1f, Path.Direction.CW)
                p.addRoundRect(RectF(14f, 5f, 18f, 19f), 1f, 1f, Path.Direction.CW)
            }
            Icon.PREV -> {
                p.addRect(RectF(5f, 5f, 7.5f, 19f), Path.Direction.CW)
                p.moveTo(19f, 5f); p.lineTo(9f, 12f); p.lineTo(19f, 19f); p.close()
            }
            Icon.NEXT -> {
                p.addRect(RectF(16.5f, 5f, 19f, 19f), Path.Direction.CW)
                p.moveTo(5f, 5f); p.lineTo(15f, 12f); p.lineTo(5f, 19f); p.close()
            }
            Icon.SHUFFLE -> {
                p.moveTo(3f, 7f); p.lineTo(6f, 7f); p.cubicTo(10f, 7f, 12f, 17f, 16f, 17f); p.lineTo(20f, 17f)
                p.moveTo(3f, 17f); p.lineTo(6f, 17f); p.cubicTo(7.6f, 17f, 8.8f, 15.4f, 9.9f, 13.5f)
                p.moveTo(14.1f, 10f); p.cubicTo(15f, 8.2f, 15.9f, 7f, 17f, 7f); p.lineTo(20f, 7f)
                p.moveTo(17f, 4f); p.lineTo(20f, 7f); p.lineTo(17f, 10f)
                p.moveTo(17f, 14f); p.lineTo(20f, 17f); p.lineTo(17f, 20f)
            }
            Icon.REPEAT, Icon.REPEAT_ONE -> {
                p.moveTo(4f, 11f); p.lineTo(4f, 9f); p.quadTo(4f, 7f, 6f, 7f); p.lineTo(19f, 7f)
                p.moveTo(16f, 4f); p.lineTo(19f, 7f); p.lineTo(16f, 10f)
                p.moveTo(20f, 13f); p.lineTo(20f, 15f); p.quadTo(20f, 17f, 18f, 17f); p.lineTo(5f, 17f)
                p.moveTo(8f, 20f); p.lineTo(5f, 17f); p.lineTo(8f, 14f)
            }
            Icon.PLUS -> { p.moveTo(12f, 5f); p.lineTo(12f, 19f); p.moveTo(5f, 12f); p.lineTo(19f, 12f) }
            Icon.CLOSE -> { p.moveTo(6f, 6f); p.lineTo(18f, 18f); p.moveTo(18f, 6f); p.lineTo(6f, 18f) }
            Icon.UP -> { p.moveTo(6f, 15f); p.lineTo(12f, 9f); p.lineTo(18f, 15f) }
            Icon.DOWN -> { p.moveTo(6f, 9f); p.lineTo(12f, 15f); p.lineTo(18f, 9f) }
            Icon.BACK -> { p.moveTo(15f, 5f); p.lineTo(8f, 12f); p.lineTo(15f, 19f) }
            Icon.NOTE -> {
                p.moveTo(9f, 18f); p.lineTo(9f, 6f); p.lineTo(19f, 4f); p.lineTo(19f, 16f)
                p.addCircle(6f, 18f, 3f, Path.Direction.CW)
                p.addCircle(16f, 16f, 3f, Path.Direction.CW)
            }
            Icon.LIST -> {
                p.moveTo(4f, 6f); p.lineTo(20f, 6f); p.moveTo(4f, 12f); p.lineTo(20f, 12f); p.moveTo(4f, 18f); p.lineTo(14f, 18f)
            }
            Icon.PLAYLIST -> {
                p.moveTo(4f, 6f); p.lineTo(16f, 6f); p.moveTo(4f, 12f); p.lineTo(16f, 12f); p.moveTo(4f, 18f); p.lineTo(11f, 18f)
                p.moveTo(17f, 15f); p.lineTo(17f, 21f); p.moveTo(14f, 18f); p.lineTo(20f, 18f)
            }
            Icon.GEAR -> {
                p.addCircle(12f, 12f, 3f, Path.Direction.CW)
                p.moveTo(19f, 12f); p.lineTo(21f, 12f); p.moveTo(3f, 12f); p.lineTo(5f, 12f)
                p.moveTo(12f, 3f); p.lineTo(12f, 5f); p.moveTo(12f, 19f); p.lineTo(12f, 21f)
                p.moveTo(17f, 7f); p.lineTo(18.5f, 5.5f); p.moveTo(5.5f, 18.5f); p.lineTo(7f, 17f)
                p.moveTo(17f, 17f); p.lineTo(18.5f, 18.5f); p.moveTo(5.5f, 5.5f); p.lineTo(7f, 7f)
            }
            Icon.SEARCH -> { p.addCircle(11f, 11f, 6f, Path.Direction.CW); p.moveTo(15.5f, 15.5f); p.lineTo(20f, 20f) }
            Icon.CHECK -> { p.moveTo(5f, 12.5f); p.lineTo(10f, 17f); p.lineTo(19f, 7f) }
            Icon.HOME -> { p.moveTo(4f, 11f); p.lineTo(12f, 4f); p.lineTo(20f, 11f); p.moveTo(6f, 10f); p.lineTo(6f, 20f); p.lineTo(18f, 20f); p.lineTo(18f, 10f) }
            Icon.TIMER -> {
                p.addCircle(12f, 13f, 8f, Path.Direction.CW)
                p.moveTo(12f, 9f); p.lineTo(12f, 13f); p.lineTo(15f, 15f)
                p.moveTo(9f, 2f); p.lineTo(15f, 2f)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val s = min(b.width(), b.height()) / 24f
        canvas.save()
        canvas.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f)
        canvas.scale(s, s)
        canvas.drawPath(path, if (filled) fill else stroke)
        if (icon == Icon.REPEAT_ONE) canvas.drawText("1", 12f, 14.8f, fill)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        fill.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** 幅に合わせて正方形になる絵 */
class SquareImage(context: Context) : android.widget.ImageView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w)
    }
}

/** 子どもを「縦横の短い方」に合わせた正方形にして、真ん中に置く（aspect を変えると、その比率で枠に収まる最大の大きさにする） */
class SquareBox(context: Context) : FrameLayout(context) {
    /** 子どもの横÷縦。1 なら正方形 */
    var aspect = 1f
        set(v) {
            if (v == field || v <= 0f) return
            field = v
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val side = when {
            w == 0 -> h
            h == 0 -> w
            else -> min(w, h)
        }
        var cw = side
        var ch = side
        if (aspect != 1f && w > 0 && h > 0) {
            cw = min(w, (h * aspect).toInt()).coerceAtLeast(1)
            ch = min(h, (w / aspect).toInt()).coerceAtLeast(1)
        }
        val ws = MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(ws, hs)
        setMeasuredDimension(if (w == 0) side else w, if (h == 0) side else h)
    }
}

/**
 * 1 レコード：回るレコードとトーンアーム。
 * 盤とラベルは一度だけ絵にしておき、あとは角度を変えて描き直すだけなので軽い。
 * 一時停止すると少しずつ減速して止まり、画面が見えていないときは描かない。
 */
class TurntableView(
    context: Context,
    private val accent: Int,
    private val bleed: Boolean = false,
    /** 1+4 ミックス：ジャケットの後ろから、半透明のレコードが半分はみ出して回る */
    private val sleeve: Boolean = false
) : View(context) {
    private val plinth = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF24222A.toInt() }
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var grooves: Bitmap? = null
    private var grooveR = 0
    private var label: Bitmap? = null
    private var sheenX = -1f
    private var sheenY = -1f
    private val jRect = RectF()
    private var jacket: Bitmap? = null
    private var jacketFor: Bitmap? = null
    private var jacketSize = 0

    /** ジャケット画像がない曲に使う絵（ミックスで使う） */
    var fallback: Bitmap? = null
        set(v) {
            if (field !== v) {
                field = v
                label = null
                invalidate()
            }
        }

    var art: Bitmap? = null
        set(v) {
            if (field !== v) {
                field = v
                label = null
                invalidate()
            }
        }
    var playing = false
        set(v) { if (field != v) { field = v; kick() } }
    var hasTrack = false
        set(v) { if (field != v) { field = v; kick() } }
    var active = true
        set(v) { if (field != v) { field = v; kick() } }
    var progress = 0f
        set(v) {
            val n = v.coerceIn(0f, 1f)
            if (abs(field - n) > 0.0005f) { field = n; kick() }
        }

    private var angle = 0f
    private var speed = 0f
    private var armF = 0f // 針の位置（0＝外側の溝、1＝内側）
    private var last = 0L
    private val motion = ValueAnimator.areAnimatorsEnabled()
    private val full = 360f / 1800f // 33⅓回転：1周1.8秒

    init {
        contentDescription = "回転するレコード"
    }

    private fun kick() {
        last = 0L
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        if (s <= 0f) return
        // 盤の中心・半径と、トーンアームの付け根
        val cx: Float
        val cy: Float
        val r: Float
        val px: Float
        val py: Float
        val u: Float // 線の太さなどの基準
        if (sleeve) {
            // ジャケット（左）と、その右端を中心に半分はみ出したレコード（右）が、枠に収まる大きさ
            val jj = min(w / 1.48f, h * 0.98f)
            val x0 = (w - jj * 1.48f) / 2f
            val y0 = (h - jj) / 2f
            jRect.set(x0, y0, x0 + jj, y0 + jj)
            cx = x0 + jj
            cy = y0 + jj / 2f
            r = jj * 0.47f
            px = 0f
            py = 0f
            u = jj
        } else if (bleed) {
            // 横向き用：画面の右半分を埋める大きさ。上下は少し画面の外へはみ出す
            cx = w * 0.48f
            cy = h * 0.5f
            r = h * 0.54f
            px = w * 0.94f
            py = h * 0.05f
            u = h
        } else {
            val ox = (w - s) / 2f
            val oy = (h - s) / 2f
            rect.set(ox, oy, ox + s, oy + s)
            c.drawRoundRect(rect, s * 0.06f, s * 0.06f, plinth)
            cx = ox + s * 0.46f
            cy = oy + s * 0.5f
            r = s * 0.42f
            px = ox + s * 0.88f
            py = oy + s * 0.13f
            u = s
        }

        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16f else (now - last).coerceIn(0L, 64L).toFloat()
        last = now
        val target = if (playing && active && motion) full else 0f
        speed += (target - speed) * min(1f, dt / 420f)
        if (abs(speed - target) < full * 0.01f) speed = target
        angle = (angle + speed * dt) % 360f
        val armTarget = if (hasTrack) progress else 0f
        armF = if (motion) armF + (armTarget - armF) * min(1f, dt / 300f) else armTarget
        if (abs(armF - armTarget) < 0.001f) armF = armTarget
        val arm = armF

        ensure(r.toInt())
        c.save()
        c.rotate(angle, cx, cy)
        bmp.alpha = if (sleeve) 150 else 255 // ミックスでは盤を半透明にして、背景の色を透かす
        grooves?.let { c.drawBitmap(it, cx - grooveR, cy - grooveR, bmp) }
        bmp.alpha = if (sleeve) 215 else 255
        label?.let { c.drawBitmap(it, cx - it.width / 2f, cy - it.height / 2f, bmp) }
        bmp.alpha = 255
        c.restore()

        // 光の反射は回さない（本物のレコードと同じ）
        if (sheenX != cx || sheenY != cy) {
            sheenX = cx
            sheenY = cy
            sheen.shader = SweepGradient(
                cx, cy,
                intArrayOf(0x00FFFFFF, 0x16FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x12FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.08f, 0.18f, 0.5f, 0.58f, 0.68f, 1f)
            )
        }
        c.drawCircle(cx, cy, r, sheen)
        p.style = Paint.Style.FILL
        p.color = 0xFF101012.toInt()
        c.drawCircle(cx, cy, r * 0.035f, p)
        p.color = 0xFFD9D4DE.toInt()
        c.drawCircle(cx, cy, r * 0.014f, p)
        if (sleeve) drawJacket(c, u) else drawArm(c, cx, cy, r, px, py, u)

        when {
            speed == 0f && arm == armTarget -> last = 0L
            speed == target && arm == armTarget -> postInvalidateDelayed(33) // 回っている間は毎秒30回で十分
            else -> postInvalidateOnAnimation()
        }
    }

    /** ミックス：レコードの手前にジャケットを置く（影は少しずらした暗い四角） */
    private fun drawJacket(c: Canvas, u: Float) {
        val src = art ?: fallback
        val size = jRect.width().toInt()
        if (src != null && size > 0 && (jacket == null || jacketFor !== src || jacketSize != size)) {
            jacket = Art.rounded(Jacket.square(context, src), size, 0.05f)
            jacketFor = src
            jacketSize = size
        }
        val rad = u * 0.05f
        p.style = Paint.Style.FILL
        p.color = 0x40000000
        rect.set(jRect.left + u * 0.015f, jRect.top + u * 0.025f, jRect.right + u * 0.015f, jRect.bottom + u * 0.025f)
        c.drawRoundRect(rect, rad, rad, p)
        val jb = jacket
        if (jb != null && src != null) {
            c.drawBitmap(jb, null, jRect, bmp)
        } else {
            p.color = 0x33FFFFFF
            c.drawRoundRect(jRect, rad, rad, p)
        }
    }

    private fun ensure(r: Int) {
        if (r <= 0) return
        if (grooves == null || grooveR != r) {
            grooveR = r
            val f = r.toFloat()
            val b = Bitmap.createBitmap(r * 2, r * 2, Bitmap.Config.ARGB_8888)
            val cv = Canvas(b)
            val gp = Paint(Paint.ANTI_ALIAS_FLAG)
            gp.color = 0xFF121114.toInt()
            cv.drawCircle(f, f, f, gp)
            gp.style = Paint.Style.STROKE
            gp.strokeWidth = max(1f, f / 160f)
            var rr = f * 0.97f
            var i = 0
            while (rr > f * 0.38f) {
                gp.color = if (i % 2 == 0) 0xFF1D1B21.toInt() else 0xFF0D0C0F.toInt()
                cv.drawCircle(f, f, rr, gp)
                rr -= gp.strokeWidth * 1.7f
                i++
            }
            gp.color = 0xFF070609.toInt()
            gp.strokeWidth = max(1.5f, f / 90f)
            for (k in floatArrayOf(0.84f, 0.69f, 0.54f)) cv.drawCircle(f, f, f * k, gp)
            grooves = b
            label = null
        }
        if (label == null) {
            val lr = max(4, (r * 0.36f).toInt())
            val lf = lr.toFloat()
            val b = Bitmap.createBitmap(lr * 2, lr * 2, Bitmap.Config.ARGB_8888)
            val cv = Canvas(b)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            lp.color = accent
            cv.drawCircle(lf, lf, lf, lp)
            val a = art ?: (if (sleeve) fallback else null)
            if (a != null) {
                lp.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                cv.drawBitmap(a, Art.centerSquare(a), Rect(0, 0, lr * 2, lr * 2), lp)
                lp.xfermode = null
            } else {
                // 画像がない曲でも回っているのが分かるように文字を入れる
                lp.color = 0xFF17161A.toInt()
                lp.textAlign = Paint.Align.CENTER
                lp.typeface = Typeface.DEFAULT_BOLD
                lp.textSize = lf * 0.2f
                cv.drawText("BG PLAYER", lf, lf * 0.62f, lp)
                lp.textSize = lf * 0.16f
                cv.drawText("33⅓ RPM", lf, lf * 1.55f, lp)
            }
            lp.style = Paint.Style.STROKE
            lp.color = 0x33000000
            lp.strokeWidth = lf * 0.05f
            cv.drawCircle(lf, lf, lf * 0.96f, lp)
            label = b
        }
    }

    /**
     * トーンアーム。付け根(px,py)から長さ len の腕の先（針）が、盤の中心から rr の溝に乗る位置を計算して描く。
     * 曲がないときは盤の外側に休ませる。
     */
    private fun drawArm(c: Canvas, cx: Float, cy: Float, r: Float, px: Float, py: Float, u: Float) {
        val dx = px - cx
        val dy = py - cy
        val d = sqrt(dx * dx + dy * dy)
        val rrMin = r * 0.42f
        val len = max(d * 0.9f, d - rrMin + u * 0.02f)
        var nx = px - len * sin(Math.toRadians(-4.0)).toFloat()
        var ny = py + len * cos(Math.toRadians(-4.0)).toFloat()
        if (hasTrack) {
            val rr = r * (0.88f - 0.46f * armF)
            // 円（中心C・半径rr）と円（中心P・半径len）の交点のうち、盤の右下側
            val a = (rr * rr - len * len + d * d) / (2f * d)
            val hh = rr * rr - a * a
            if (hh > 0f) {
                val hgt = sqrt(hh)
                val bx = cx + a * dx / d
                val by = cy + a * dy / d
                val ox1 = bx - hgt * dy / d
                val oy1 = by + hgt * dx / d
                val ox2 = bx + hgt * dy / d
                val oy2 = by - hgt * dx / d
                val cross1 = dx * (oy1 - cy) - dy * (ox1 - cx)
                if (cross1 > 0f) { nx = ox1; ny = oy1 } else { nx = ox2; ny = oy2 }
            }
        }
        // 腕と、先端の針の部品（ヘッドシェル）
        val mx = px + (nx - px) * 0.8f
        val my = py + (ny - py) * 0.8f
        p.style = Paint.Style.FILL
        p.color = 0xFF3A3640.toInt()
        c.drawCircle(px, py, u * 0.065f, p)
        p.color = 0xFFD9D4DE.toInt()
        c.drawCircle(px, py, u * 0.03f, p)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = u * 0.018f
        c.drawLine(px, py, mx, my, p)
        c.drawLine(mx, my, nx, ny, p)
        p.strokeWidth = u * 0.042f
        p.color = 0xFFBFB8C6.toInt()
        c.drawLine(nx - (nx - mx) * 0.5f, ny - (ny - my) * 0.5f, nx, ny, p)
        p.style = Paint.Style.FILL
    }
}

/** 4 ジャケット色：背景の色とぼんやりした光。曲が変わると色がゆっくり移る */
class GlowView(context: Context) : View(context) {
    private var from: Tint? = null
    private var to: Tint = SCENES[2].tint
    private var f = 1f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setTint(t: Tint, animate: Boolean) {
        val cur = current()
        anim?.cancel()
        from = cur
        to = t
        if (!animate) {
            f = 1f
            invalidate()
            return
        }
        f = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            addUpdateListener { f = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun bgNow(): Int = current().bg

    private fun mix(a: Int, b: Int) = ColorUtils.blendARGB(a, b, f)

    private fun current(): Tint {
        val fr = from ?: return to
        if (f >= 1f) return to
        return Tint(mix(fr.bg, to.bg), mix(fr.glow, to.glow), mix(fr.sea, to.sea))
    }

    private fun alpha(c: Int, a: Float) = ColorUtils.setAlphaComponent(c, (a * 255).toInt())

    override fun onDraw(c: Canvas) {
        val t = current()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        c.drawColor(t.bg)
        val big = max(w, h)
        p.shader = RadialGradient(
            w * 0.78f, h * 0.02f, big * 0.55f,
            intArrayOf(alpha(t.glow, 0.9f), alpha(t.glow, 0.35f), alpha(t.glow, 0f)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(
            w * 0.05f, h * 0.92f, big * 0.6f,
            intArrayOf(alpha(t.sea, 0.75f), alpha(t.sea, 0f)),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
    }
}

/** プレイリストのカードに出す、4曲分のジャケット（レコード版は盤） */
class MosaicView(context: Context, private val record: Boolean) : View(context) {
    private val slots = arrayOfNulls<Song>(4)
    private val bmps = arrayOfNulls<Bitmap>(4)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()

    fun set(songs: List<Song>) {
        for (i in 0..3) {
            val s = songs.getOrNull(i)
            slots[i] = s
            bmps[i] = null
            if (s != null) {
                Art.thumb(context, s, if (record) Art.CIRCLE else Art.ROUNDED) { b ->
                    if (slots[i] === s && b != null) {
                        bmps[i] = b
                        invalidate()
                    }
                }
            }
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        if (w <= 0f) return
        p.style = Paint.Style.FILL
        p.color = if (record) 0xFF17161A.toInt() else 0x40000000
        r.set(0f, 0f, w, w)
        c.drawRoundRect(r, w * 0.07f, w * 0.07f, p)
        val pad = w * 0.045f
        val gap = w * 0.03f
        val cell = (w - pad * 2 - gap) / 2f
        for (i in 0..3) {
            val x = pad + (i % 2) * (cell + gap)
            val y = pad + (i / 2) * (cell + gap)
            val s = slots[i]
            val b = bmps[i]
            if (record) {
                val cx = x + cell / 2f
                val cy = y + cell / 2f
                val rr = cell / 2f
                p.style = Paint.Style.FILL
                p.color = 0xFF0F0E11.toInt()
                c.drawCircle(cx, cy, rr, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = rr * 0.035f
                p.color = 0xFF2A2730.toInt()
                c.drawCircle(cx, cy, rr * 0.86f, p)
                c.drawCircle(cx, cy, rr * 0.7f, p)
                p.style = Paint.Style.FILL
                val lr = rr * 0.42f
                if (b != null) {
                    r.set(cx - lr, cy - lr, cx + lr, cy + lr)
                    c.drawBitmap(b, null, r, p)
                } else {
                    p.color = if (s != null) discColor(s.title) else 0xFF3A3640.toInt()
                    c.drawCircle(cx, cy, lr, p)
                }
            } else {
                r.set(x, y, x + cell, y + cell)
                when {
                    b != null -> c.drawBitmap(b, null, r, p)
                    s != null -> c.drawBitmap(Art.scene(sceneIndex(s.title), 128, 0.16f), null, r, p)
                    else -> {
                        p.color = 0x1FFFFFFF
                        c.drawRoundRect(r, cell * 0.16f, cell * 0.16f, p)
                    }
                }
            }
        }
    }
}
