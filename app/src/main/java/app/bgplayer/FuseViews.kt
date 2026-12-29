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
    /** 横向きのカセットなど、枠いっぱいに描くとき */
    var fill = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 今の曲の番号（CDの液晶に出す） */
    var track = "01"
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 絵を枠の上端にそろえる（カセットの上にキーを並べるとき） */
    var alignTop = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 飾りを減らした表示（カセット：上の帯と曲名を出さず、ジャケットと残り時間だけ） */
    var plain = false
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
 * CD（ディスクマン）：けむり色のふたの中で、今の曲のジャケットを刷ったCDが回る。
 * 手前の小さな液晶に、曲の番号と残り時間。CDは曲が流れている間だけ回る。
 */
class CdFuseView(context: Context) : FuseView(context) {
    override val degPerMs = 360f / 3000f
    private val m = Matrix()
    private val body = RectF()
    private val rect = RectF()
    private val lcd = RectF()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private var paintsFor = -1f
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        color = 0xFF1F2A18.toInt()
    }
    private var shader: BitmapShader? = null
    private var shaderFor: Bitmap? = null

    override fun artChanged() { shader = null }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        step()
        // 本体（縦が少し長い角丸の四角）
        val bw = min(w * 0.98f, h / 1.08f)
        val bh = bw * 1.08f
        val top = if (alignTop) 0f else (h - bh) / 2f
        body.set((w - bw) / 2f, top, (w + bw) / 2f, top + bh)
        val cx = body.centerX()
        val cy = body.top + bw * 0.5f
        if (paintsFor != bw + body.top) {
            bodyPaint.shader = android.graphics.LinearGradient(body.left, body.top, body.right, body.bottom,
                0xFF4A4C55.toInt(), 0xFF2C2D33.toInt(), Shader.TileMode.CLAMP)
            sheen.shader = android.graphics.SweepGradient(cx, cy,
                intArrayOf(0x00FFFFFF, 0x47FFFFFF, 0x2E78C8FF, 0x00FFFFFF, 0x00FFFFFF, 0x38FFB4DC, 0x00FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.08f, 0.16f, 0.28f, 0.55f, 0.66f, 0.78f, 1f))
            gloss.shader = android.graphics.LinearGradient(cx - bw * 0.43f, cy - bw * 0.43f, cx, cy,
                0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            paintsFor = bw + body.top
        }
        val r = bw * 0.13f
        c.drawRoundRect(body, r, r, bodyPaint)

        // ふた
        val rLid = bw * 0.43f
        p.style = Paint.Style.FILL
        p.color = 0xD914161C.toInt()
        c.drawCircle(cx, cy, rLid, p)

        // CD：表面に今の曲のジャケット
        val rd = bw * 0.385f
        val pic = picture()
        if (pic != null) {
            if (shader == null || shaderFor !== pic) {
                shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderFor = pic
            }
            rect.set(cx - rd, cy - rd, cx + rd, cy + rd)
            coverMatrix(pic, rect, m)
            m.postRotate(angle, cx, cy)
            shader?.setLocalMatrix(m)
            bmpPaint.shader = shader
            c.drawCircle(cx, cy, rd, bmpPaint)
            bmpPaint.shader = null
        } else {
            p.color = 0xFFB9BCC6.toInt()
            c.drawCircle(cx, cy, rd, p)
        }
        c.drawCircle(cx, cy, rd, sheen)
        p.color = 0xBFE6E6EB.toInt()
        c.drawCircle(cx, cy, rd * 0.22f, p)
        p.color = 0xFF2C2D33.toInt()
        c.drawCircle(cx, cy, rd * 0.09f, p)
        // ふたの光
        c.drawCircle(cx, cy, rLid, gloss)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(1.5f)
        p.color = 0x17FFFFFF
        c.drawCircle(cx, cy, rLid, p)

        // 手前の液晶：曲の番号と残り時間
        val lh = bw * 0.09f
        lcd.set(body.left + bw * 0.17f, body.bottom - bw * 0.04f - lh, body.right - bw * 0.17f, body.bottom - bw * 0.04f)
        p.style = Paint.Style.FILL
        p.color = 0xFFA9B89A.toInt()
        c.drawRoundRect(lcd, lh * 0.2f, lh * 0.2f, p)
        mono.textSize = lh * 0.56f
        val ty = lcd.centerY() + mono.textSize * 0.36f
        mono.textAlign = Paint.Align.LEFT
        c.drawText("TR $track", lcd.left + lh * 0.35f, ty, mono)
        mono.textAlign = Paint.Align.RIGHT
        c.drawText((if (side == "A") "作 " else "休 ") + timeText, lcd.right - lh * 0.35f, ty, mono)
    }
}

/**
 * 融合6 カセット：ラベル全体に今の曲のジャケットを敷き、その上に小窓とリール。
 * 左のリールに巻かれたテープが残り時間で、右に巻き取られるほど休憩が近い。休憩中はB面。
 * fill のとき（横向き）は、画面いっぱいがカセットになり、上の帯と下の段に操作を重ねる。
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

    /** 横向きで、上の帯（タイマーの操作を重ねる所）と下の段（曲の操作を重ねる所）の高さ */
    val stripDp = 60f
    val bottomDp = 84f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        step()
        val radius: Float
        val stripH: Float
        val bottomBand: Float
        if (fill) {
            body.set(dp(6f), dp(6f), w - dp(6f), h - dp(6f))
            radius = dp(22f)
            label.set(body.left + dp(12f), body.top + dp(12f), body.right - dp(12f), body.bottom - dp(bottomDp))
            stripH = dp(stripDp)
            bottomBand = dp(bottomDp)
        } else {
            val bw = min(w * 0.98f, h * 1.55f)
            val bh = bw / 1.55f
            val y0 = if (alignTop) 0f else (h - bh) / 2f
            body.set((w - bw) / 2f, y0, (w + bw) / 2f, y0 + bh)
            val u = bw / 350f
            radius = 18f * u
            label.set(body.left + 18f * u, body.top + 16f * u, body.right - 18f * u, body.bottom - 60f * u)
            stripH = 36f * u
            bottomBand = 60f * u
        }
        p.style = Paint.Style.FILL
        p.color = 0xFF2E2C33.toInt()
        c.drawRoundRect(body, radius, radius, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(1.5f)
        p.color = 0xFF3C3A42.toInt()
        c.drawRoundRect(body, radius, radius, p)

        // 下の台形（たて向きのとき）。横向きはここに曲の操作が重なる
        p.style = Paint.Style.FILL
        if (!fill) {
            p.color = 0xFF3A3840.toInt()
            val bw = body.width()
            path.reset()
            path.moveTo(body.left + bw * 0.28f, body.bottom - bottomBand * 0.66f)
            path.lineTo(body.right - bw * 0.28f, body.bottom - bottomBand * 0.66f)
            path.lineTo(body.right - bw * 0.24f, body.bottom)
            path.lineTo(body.left + bw * 0.24f, body.bottom)
            path.close()
            c.drawPath(path, p)
        }

        // ラベル：ジャケットを全体に敷く
        val lr = radius * 0.55f
        c.save()
        path.reset()
        path.addRoundRect(label, lr, lr, Path.Direction.CW)
        c.clipPath(path)
        val pic = picture()
        if (pic != null) {
            if (shader == null || shaderFor !== pic) {
                shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderFor = pic
            }
            coverMatrix(pic, label, m)
            shader?.setLocalMatrix(m)
            bmpPaint.shader = shader
            c.drawRect(label, bmpPaint)
            bmpPaint.shader = null
        } else {
            p.color = 0xFFEFE8DA.toInt()
            c.drawRect(label, p)
        }
        // 上の帯（曲名やタイマーの操作を読みやすくする暗い帯）。飾りを減らした表示では出さない
        strip.set(label.left, label.top, label.right, label.top + if (plain) 0f else stripH)
        if (!plain) {
            p.color = 0x9E0F0E12.toInt()
            c.drawRect(strip, p)
        }
        c.restore()

        if (plain) {
            // 何も書かない（ジャケットと残り時間だけ）
        } else if (!fill) {
            text.color = 0xFFFFFFFF.toInt()
            text.textSize = stripH * 0.42f
            val ty = strip.centerY() + text.textSize * 0.36f
            c.drawText(side, strip.left + stripH * 0.34f, ty, text)
            val tx = strip.left + stripH * 0.9f
            val maxW = strip.right - tx - stripH * 0.3f
            var t = title
            if (text.measureText(t) > maxW) {
                while (t.isNotEmpty() && text.measureText("$t…") > maxW) t = t.dropLast(1)
                t = "$t…"
            }
            c.drawText(t, tx, ty, text)
        } else {
            // 横向きでは帯の右端に A面・B面 だけ
            text.color = 0xFFFFFFFF.toInt()
            text.textSize = dp(13f)
            text.textAlign = Paint.Align.RIGHT
            c.drawText(if (side == "A") "A面" else "B面", strip.right - dp(14f), label.bottom - dp(12f), text)
            text.textAlign = Paint.Align.LEFT
        }

        // 小窓
        val aTop = strip.bottom
        val aBot = label.bottom
        val winH = min((aBot - aTop) * 0.70f, label.width() * 0.28f)
        val winW = min(label.width() * 0.70f, winH * 3.1f)
        val wcx = label.centerX()
        val wcy = (aTop + aBot) / 2f
        win.set(wcx - winW / 2f, wcy - winH / 2f, wcx + winW / 2f, wcy + winH / 2f)
        p.color = 0xE61A1820.toInt()
        c.drawRoundRect(win, winH / 2f, winH / 2f, p)

        // テープの量：左＝残り、右＝過ぎた分（面積が時間に比例するように半径を決める）
        val cxL = win.left + winH * 0.5f
        val cxR = win.right - winH * 0.5f
        val r0 = winH * 0.24f
        val r1 = winH * 0.47f
        val f = 1f - timerFrac
        val rl = sqrt(r0 * r0 + f * (r1 * r1 - r0 * r0))
        val rr = sqrt(r0 * r0 + (1f - f) * (r1 * r1 - r0 * r0))
        p.color = 0xFF4A3426.toInt()
        c.drawCircle(cxL, wcy, rl, p)
        c.drawCircle(cxR, wcy, rr, p)
        hub(c, cxL, wcy, winH * 0.2f)
        hub(c, cxR, wcy, winH * 0.2f)

        // 残り時間の小窓
        val lw = min(winW - winH * 2.1f, winH * 1.5f)
        val lh = winH * 0.34f
        lcd.set(wcx - lw / 2f, wcy - lh / 2f, wcx + lw / 2f, wcy + lh / 2f)
        p.color = 0xFF101014.toInt()
        c.drawRoundRect(lcd, lh * 0.18f, lh * 0.18f, p)
        mono.color = accent
        mono.textSize = lh * 0.66f
        c.drawText(timeText, lcd.centerX(), lcd.centerY() + mono.textSize * 0.36f, mono)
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
