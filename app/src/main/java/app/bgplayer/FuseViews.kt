package app.bgplayer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * タイマーと曲をひとつの絵にまとめた画面の共通部分。
 * timerFrac：タイマーの経過（0＝始まり、1＝終わり）、songFrac：曲の進み具合。
 * 回る部分は、曲が流れていて画面が見えているときだけ動かす。
 */
abstract class FuseView(context: Context) : View(context) {
    var art: Bitmap? = null
        set(v) { if (field !== v) { field = v; artChanged(); invalidate() } }
    var fallback: Bitmap? = null
        set(v) { if (field !== v) { field = v; artChanged(); invalidate() } }
    var playing = false
        set(v) { if (field != v) { field = v; kick() } }
    var active = true
        set(v) { if (field != v) { field = v; kick() } }
    var timerFrac = 0f
        set(v) {
            val n = v.coerceIn(0f, 1f)
            if (abs(field - n) > 0.0005f) { field = n; invalidate() }
        }
    var songFrac = 0f
        set(v) {
            val n = v.coerceIn(0f, 1f)
            if (abs(field - n) > 0.0005f) { field = n; invalidate() }
        }
    var timeText = "25:00"
        set(v) { if (field != v) { field = v; invalidate() } }
    var accent = 0xFFF4B740.toInt()
        set(v) { if (field != v) { field = v; invalidate() } }
    var title = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var side = "A"
        set(v) { if (field != v) { field = v; invalidate() } }

    /** 回る部品の角度（度） */
    protected var angle = 0f
    private var speed = 0f
    private var last = 0L
    private val motion = ValueAnimator.areAnimatorsEnabled()
    protected open val spins = true
    protected open val degPerMs = 360f / 1800f

    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    protected fun dp(v: Float) = v * resources.displayMetrics.density

    protected open fun artChanged() {}

    protected fun picture(): Bitmap? = art ?: fallback

    private fun kick() {
        last = 0L
        postInvalidateOnAnimation()
    }

    /** 角度を進めて、まだ動いていれば次の描画を頼む */
    protected fun step() {
        if (!spins) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 16L else min(64L, now - last)
        last = now
        val target = if (playing && active && motion) 1f else 0f
        speed += (target - speed) * min(1f, dt / 400f)
        if (abs(speed - target) < 0.01f) speed = target
        angle = (angle + speed * degPerMs * dt) % 360f
        if (speed > 0f && active) postInvalidateOnAnimation()
    }

    /** 画像を、rect をすき間なく覆う大きさ・位置にする行列（真ん中を切り出す） */
    protected fun coverMatrix(b: Bitmap, rect: RectF, m: Matrix) {
        val s = max(rect.width() / b.width, rect.height() / b.height)
        m.reset()
        m.setScale(s, s)
        m.postTranslate(rect.centerX() - b.width * s / 2f, rect.centerY() - b.height * s / 2f)
    }
}

/**
 * 融合2 レコードの二重リング：外の輪がタイマーの残り時間、盤のまわりを回る白い点が曲の進み具合。
 * 真ん中のラベルが今の曲のジャケットで、曲が流れている間だけ回る。
 */
class RingFuseView(context: Context) : FuseView(context) {
    private val m = Matrix()
    private val rect = RectF()
    private var grooves: Bitmap? = null
    private var grooveSize = 0
    private var shader: BitmapShader? = null
    private var shaderFor: Bitmap? = null

    override fun artChanged() { shader = null }

    private fun grooveBitmap(r: Int): Bitmap {
        grooves?.let { if (grooveSize == r) return it }
        val b = Bitmap.createBitmap(r * 2, r * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        gp.color = 0xFF1B1A1F.toInt()
        c.drawCircle(r.toFloat(), r.toFloat(), r.toFloat(), gp)
        gp.style = Paint.Style.STROKE
        gp.strokeWidth = max(1f, dp(1f))
        gp.color = 0xFF2A2930.toInt()
        var rr = r - dp(3f)
        while (rr > r * 0.44f) {
            c.drawCircle(r.toFloat(), r.toFloat(), rr, gp)
            rr -= dp(3.2f)
        }
        grooves = b
        grooveSize = r
        return b
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        step()
        val cx = width / 2f
        val cy = height / 2f
        val ringW = max(dp(6f), s * 0.035f)
        val rRing = s / 2f - ringW / 2f - dp(2f)

        // 外の輪：暗い部分＝過ぎた時間、色の部分＝残り時間
        p.style = Paint.Style.STROKE
        p.strokeWidth = ringW
        p.strokeCap = Paint.Cap.BUTT
        p.color = 0xFF2A2830.toInt()
        rect.set(cx - rRing, cy - rRing, cx + rRing, cy + rRing)
        c.drawCircle(cx, cy, rRing, p)
        val sweep = 360f * (1f - timerFrac)
        if (sweep > 0.5f) {
            p.color = accent
            p.strokeCap = Paint.Cap.ROUND
            c.drawArc(rect, -90f + 360f * timerFrac, sweep, false, p)
        }

        // 盤
        val rd = (rRing - ringW / 2f - s * 0.04f).toInt()
        if (rd > 0) c.drawBitmap(grooveBitmap(rd), cx - rd, cy - rd, null)

        // ラベル（ジャケットを丸く切り抜いて回す）
        val rl = rd * 0.42f
        val pic = picture()
        if (pic != null) {
            if (shader == null || shaderFor !== pic) {
                shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderFor = pic
            }
            rect.set(cx - rl, cy - rl, cx + rl, cy + rl)
            coverMatrix(pic, rect, m)
            m.postRotate(angle, cx, cy)
            shader?.setLocalMatrix(m)
            bmpPaint.shader = shader
            c.drawCircle(cx, cy, rl, bmpPaint)
            bmpPaint.shader = null
        } else {
            p.style = Paint.Style.FILL
            p.color = 0xFF3A3840.toInt()
            c.drawCircle(cx, cy, rl, p)
        }
        p.style = Paint.Style.FILL
        p.color = 0xFF16151A.toInt()
        c.drawCircle(cx, cy, max(dp(4f), rl * 0.09f), p)

        // 曲の進み具合：ラベルのまわりを回る白い点
        val ro = rl + s * 0.035f
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(1.5f)
        p.color = 0x24FFFFFF
        c.drawCircle(cx, cy, ro, p)
        val a = Math.toRadians((-90f + 360f * songFrac).toDouble())
        val dx = cx + ro * cos(a).toFloat()
        val dy = cy + ro * sin(a).toFloat()
        p.style = Paint.Style.FILL
        p.color = 0x40FFFFFF
        c.drawCircle(dx, dy, s * 0.03f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(dx, dy, s * 0.017f, p)
    }
}

/**
 * 融合5 数字の中にジャケット：残り時間の大きな数字（分と秒の2段）を、今の曲のジャケットで塗る。
 * 動く部分がないので、数字が変わったときだけ描き直す。
 */
class TypeFuseView(context: Context) : FuseView(context) {
    override val spins = false
    private val m = Matrix()
    private val rect = RectF()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.04f
    }
    private var shader: BitmapShader? = null
    private var shaderFor: Bitmap? = null

    override fun artChanged() { shader = null }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val parts = timeText.split(":")
        val top = parts.getOrElse(0) { "00" }.padStart(2, '0')
        val bottom = parts.getOrElse(1) { "00" }
        // 横幅と高さの両方に収まる文字の大きさ
        text.textSize = 100f
        val wide = max(text.measureText(top), text.measureText(bottom))
        val capRatio = 0.72f
        val gapRatio = 0.10f
        val byW = 100f * (w * 0.94f) / wide
        val byH = h * 0.94f / (capRatio * 2f + gapRatio)
        val size = min(byW, byH)
        text.textSize = size
        val cap = size * capRatio
        val gap = size * gapRatio
        val blockH = cap * 2f + gap
        val y0 = (h - blockH) / 2f
        val base1 = y0 + cap
        val base2 = base1 + gap + cap

        val pic = picture()
        if (pic != null) {
            if (shader == null || shaderFor !== pic) {
                shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderFor = pic
            }
            val bw = min(w, wide * size / 100f)
            rect.set(w / 2f - bw / 2f, y0, w / 2f + bw / 2f, y0 + blockH)
            coverMatrix(pic, rect, m)
            shader?.setLocalMatrix(m)
            text.shader = shader
        } else {
            text.shader = null
            text.color = accent
        }
        c.drawText(top, w / 2f, base1, text)
        c.drawText(bottom, w / 2f, base2, text)
        text.shader = null
    }
}

/**
 * 融合6 カセットのテープ量：左のリールに巻かれたテープが残り時間、右に巻き取られるほど休憩が近い。
 * ラベルの帯は今の曲のジャケット、真ん中の小窓に残り時間。リールは曲が流れている間だけ回る。
 */
class TapeFuseView(context: Context) : FuseView(context) {
    override val degPerMs = 360f / 2400f
    private val m = Matrix()
    private val body = RectF()
    private val label = RectF()
    private val strip = RectF()
    private val win = RectF()
    private val lcd = RectF()
    private val path = Path()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private var shader: BitmapShader? = null
    private var shaderFor: Bitmap? = null

    override fun artChanged() { shader = null }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        step()
        // 本体の大きさ（横：縦＝1.55：1）
        val bw = min(w * 0.98f, h * 1.55f)
        val bh = bw / 1.55f
        body.set((w - bw) / 2f, (h - bh) / 2f, (w + bw) / 2f, (h + bh) / 2f)
        val u = bw / 350f
        p.style = Paint.Style.FILL
        p.color = 0xFF2E2C33.toInt()
        c.drawRoundRect(body, 18f * u, 18f * u, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * u
        p.color = 0xFF3C3A42.toInt()
        c.drawRoundRect(body, 18f * u, 18f * u, p)

        // 下の台形
        p.style = Paint.Style.FILL
        p.color = 0xFF3A3840.toInt()
        path.reset()
        path.moveTo(body.left + 98f * u, body.bottom - 40f * u)
        path.lineTo(body.right - 98f * u, body.bottom - 40f * u)
        path.lineTo(body.right - 84f * u, body.bottom)
        path.lineTo(body.left + 84f * u, body.bottom)
        path.close()
        c.drawPath(path, p)

        // ラベル
        label.set(body.left + 18f * u, body.top + 16f * u, body.right - 18f * u, body.top + 166f * u)
        p.color = 0xFFEFE8DA.toInt()
        c.drawRoundRect(label, 10f * u, 10f * u, p)

        // ラベルの帯：ジャケットを横長に切り出して敷き、その上に曲名
        strip.set(label.left, label.top, label.right, label.top + 36f * u)
        c.save()
        path.reset()
        path.addRoundRect(strip, floatArrayOf(10f * u, 10f * u, 10f * u, 10f * u, 0f, 0f, 0f, 0f), Path.Direction.CW)
        c.clipPath(path)
        val pic = picture()
        if (pic != null) {
            if (shader == null || shaderFor !== pic) {
                shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderFor = pic
            }
            coverMatrix(pic, strip, m)
            shader?.setLocalMatrix(m)
            bmpPaint.shader = shader
            c.drawRect(strip, bmpPaint)
            bmpPaint.shader = null
            p.color = 0x73000000
            c.drawRect(strip, p)
        } else {
            p.color = accent
            c.drawRect(strip, p)
        }
        c.restore()
        text.color = 0xFFFFFFFF.toInt()
        text.textSize = 15f * u
        val ty = strip.centerY() + 5.5f * u
        c.drawText(side, strip.left + 12f * u, ty, text)
        val maxW = strip.width() - 44f * u
        var t = title
        if (text.measureText(t) > maxW) {
            while (t.isNotEmpty() && text.measureText("$t…") > maxW) t = t.dropLast(1)
            t = "$t…"
        }
        c.drawText(t, strip.left + 32f * u, ty, text)

        // 窓
        win.set(label.left + 32f * u, label.top + 52f * u, label.right - 32f * u, label.top + 138f * u)
        p.color = 0xFF1A1820.toInt()
        c.drawRoundRect(win, win.height() / 2f, win.height() / 2f, p)

        // テープの量：左＝残り、右＝過ぎた分（面積が時間に比例するように半径を決める）
        val cy = win.centerY()
        val cxL = label.left + label.width() * 0.27f
        val cxR = label.left + label.width() * 0.73f
        val r0 = 22f * u
        val r1 = 56f * u
        val f = 1f - timerFrac
        val rl = sqrt(r0 * r0 + f * (r1 * r1 - r0 * r0))
        val rr = sqrt(r0 * r0 + (1f - f) * (r1 * r1 - r0 * r0))
        p.color = 0xFF4A3426.toInt()
        c.drawCircle(cxL, cy, rl, p)
        c.drawCircle(cxR, cy, rr, p)
        hub(c, cxL, cy, 18f * u)
        hub(c, cxR, cy, 18f * u)

        // 残り時間の小窓
        lcd.set(label.centerX() - 42f * u, cy - 13f * u, label.centerX() + 42f * u, cy + 13f * u)
        p.color = 0xFF101014.toInt()
        c.drawRoundRect(lcd, 4f * u, 4f * u, p)
        mono.color = accent
        mono.textSize = 16f * u
        c.drawText(timeText, lcd.centerX(), lcd.centerY() + 5.5f * u, mono)
    }

    private fun hub(c: Canvas, cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.FILL
        p.color = 0xFFF2EFE9.toInt()
        c.drawCircle(cx, cy, r, p)
        p.color = 0xFFBDB5A6.toInt()
        for (k in 0 until 6) {
            val a = Math.toRadians((angle + k * 60f).toDouble())
            val x = cx + r * 0.62f * cos(a).toFloat()
            val y = cy + r * 0.62f * sin(a).toFloat()
            c.drawCircle(x, y, r * 0.2f, p)
        }
        p.color = 0xFF2E2C33.toInt()
        c.drawCircle(cx, cy, r * 0.28f, p)
    }
}
