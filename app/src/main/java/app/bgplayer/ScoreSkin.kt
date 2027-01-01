package app.bgplayer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.graphics.ColorUtils
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 「楽譜」の画面の、背景と操作の見せ方（開発用で見比べている8つの案）。並べ方は MainActivity の buildSkin。
 * どれにするか決まったら、残すものを楽譜の設定へ移し、使わないものはここと buildSkin から消す。
 */
object Skins {
    const val NONE = "" // 今のまま
    const val GRAIN = "grain"
    const val GLOW = "glow"
    const val DUNES = "dunes"
    const val ARC = "arc"
    const val PAPER = "paper"
    const val GLASS = "glass"
    const val HUSH = "hush"
    const val BIG = "big"

    /** ジャケットからとった、いちばん目立つ色 */
    fun accent(skin: String, art: Bitmap): Int = ScoreColors.palette(art, 1, false, skin == PAPER)[0]

    fun colors(skin: String, art: Bitmap): Colors {
        val a = accent(skin, art)
        val light = skin == PAPER
        val bg = when (skin) {
            GLOW -> ScoreColors.mix(0xFF131216.toInt(), Art.capLum(a, .03), .3f)
            ARC -> ScoreColors.mix(ScoreColors.PAPER, a, .03f)
            PAPER -> 0xFFECE5D8.toInt()
            GLASS -> 0xFF1D1B1B.toInt()
            HUSH -> 0xFF121212.toInt()
            BIG -> 0xFF1F1D1D.toInt()
            else -> ScoreColors.PAPER
        }
        val ink = if (light) 0xFF2B2724.toInt() else 0xFFF3F0E8.toInt()
        return Colors(
            bg = bg,
            surface = ScoreColors.mix(bg, ink, .08f),
            ink = ink,
            mute = if (light) 0xFF6B6157.toInt() else 0xFFB3ADA5.toInt(),
            accent = a,
            onAccent = ink, // 再生ボタンは塗らずに輪だけなので、中の絵は文字と同じ色
            line = ScoreColors.mix(bg, ink, .14f),
            track = ScoreColors.mix(bg, ink, .28f),
            tabOff = if (light) 0xFF7D7268.toInt() else 0xFF9A948C.toInt(),
            jacket = false
        )
    }
}

/** 画面いっぱいの背景。絵の真ん中（cx, cy）が分かると、余光の中心をそこに合わせる */
@SuppressLint("ViewConstructor")
class SkinBack(context: Context) : View(context) {
    private var skin = Skins.NONE
    private var ui: Colors? = null
    private var px = -1f
    private var py = -1f
    private val p = Paint()
    private val dust = Paint()
    private val star = Paint(Paint.ANTI_ALIAS_FLAG)

    fun show(skin: String, ui: Colors) {
        this.skin = skin
        this.ui = ui
        dust.shader = null
        remake()
    }

    fun center(x: Float, y: Float) {
        if (x == px && y == py) return
        px = x; py = y
        remake()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = remake()

    private fun remake() {
        val u = ui ?: return
        if (width == 0 || height == 0) return
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = when (skin) {
            Skins.GLOW -> {
                // 線の色は黒い紙の上で見えるように選んでいるので、明るくしすぎない
                val lit = Art.capLum(u.accent, .05)
                RadialGradient(
                    if (px < 0) w / 2 else px, if (py < 0) h * .36f else py, max(w, h) * .62f,
                    intArrayOf(lit, ScoreColors.mix(u.bg, lit, .52f), u.bg), floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP
                )
            }
            Skins.ARC -> LinearGradient(0f, 0f, 0f, h * .75f, ScoreColors.mix(u.bg, Art.capLum(u.accent, .05), .45f), u.bg, Shader.TileMode.CLAMP)
            else -> null
        }
        p.color = u.bg
        if (dust.shader == null) dust.shader = BitmapShader(grain(u.ink == 0xFF2B2724.toInt()), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawRect(0f, 0f, w, h, p)
        when (skin) {
            Skins.GRAIN, Skins.GLOW, Skins.PAPER, Skins.BIG -> c.drawRect(0f, 0f, w, h, dust)
            Skins.HUSH -> {
                val r = java.util.Random(5)
                val d = resources.displayMetrics.density
                repeat(200) {
                    star.color = 0xFFF3EEDD.toInt()
                    star.alpha = (r.nextFloat() * 90).toInt()
                    val x = r.nextFloat() * w; val y = r.nextFloat() * h
                    c.drawCircle(x, y, d * if (r.nextFloat() > .9f) .7f else .4f, star)
                }
            }
        }
    }

    private companion object {
        private val made = HashMap<Boolean, Bitmap>()

        /** 紙の粒。くり返して敷く */
        fun grain(light: Boolean): Bitmap = made.getOrPut(light) {
            val n = 256
            val r = java.util.Random(11)
            Bitmap.createBitmap(IntArray(n * n) {
                if (r.nextFloat() > .3f) 0
                else if (light) Color.argb((r.nextFloat() * 42).toInt(), 107, 90, 69)
                else if (r.nextBoolean()) Color.argb((r.nextFloat() * 26).toInt(), 255, 255, 255)
                else Color.argb((r.nextFloat() * 60).toInt(), 0, 0, 0)
            }, n, n, Bitmap.Config.ARGB_8888)
        }
    }
}

/** 再生位置のバー。動かし方は SeekBar のままで、見た目だけを変えたもの */
@SuppressLint("ViewConstructor")
class SkinSeek(context: Context, private val style: Int) : SeekBar(context) {
    companion object {
        const val LINE = 0
        const val SAND = 1 // 砂粒のバー
        const val DUNE = 2 // 曲の音の強さが、砂の山の高さになる
        private const val DOTS = 900
        private val io = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
    }

    var played = Color.WHITE
        set(v) { if (field != v) { field = v; shade = null; invalidate() } }
    var rest = Color.GRAY
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 指で動かせる高さ（上から）。その下は、上に重ねたボタンの場所 */
    var grip = Int.MAX_VALUE
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val dots = FloatArray(DOTS * 2)
    private var dotW = 0

    private var song: String? = null
    private var sand: Bitmap? = null // 砂の山の形（濃さだけ。色は描くときにつける）
    private var shade: Shader? = null
    private var madeAt = 0L
    private var making = false

    override fun setProgress(progress: Int) {
        super.setProgress(progress)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y > grip) return false
        invalidate()
        return super.onTouchEvent(event)
    }

    /** 砂の山：流れている曲の名前を伝える。聴き進めるにつれて、ときどき作り直す */
    fun listen(title: String, playing: Boolean) {
        if (style != DUNE || width == 0) return
        val now = SystemClock.uptimeMillis()
        if (making || (title == song && sand != null && (!playing || now - madeAt < 4000))) return
        val first = sand == null || title != song
        song = title
        madeAt = now
        val raw = FloatArray(ScoreMap.BINS)
        ScoreMap.of(context, title).read(0, 1, raw)
        val w = width; val h = height
        if (first) { sand = dune(raw, w, h); shade = null; invalidate(); return }
        making = true
        io.execute {
            val b = dune(raw, w, h)
            main.post { making = false; if (song == title && w == width && h == height) { sand = b; invalidate() } }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sand = null
        shade = null
        song?.let { s -> post { listen(s, true) } }
    }

    private fun dune(raw: FloatArray, w: Int, h: Int): Bitmap {
        val n = raw.size
        // まだ聴いていない所（-1）は平らな砂
        val v = FloatArray(n) { if (raw[it] < 0) .1f else .14f + .86f * raw[it] * raw[it] }
        val soft = FloatArray(n) { i ->
            var s = 0f; var k = 0f
            for (o in -5..5) { val g = 6f - kotlin.math.abs(o); s += g * v[(i + o).coerceIn(0, n - 1)]; k += g }
            s / k
        }
        val crest = min(grip, h) * .88f
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val c = Canvas(b)
        val r = java.util.Random(3)
        val levels = 8
        val total = min(46000, (w / d * (h / d) * .62f).toInt())
        val at = Array(levels) { FloatArray(total * 2) }
        val cnt = IntArray(levels)
        repeat(total) {
            val u = r.nextFloat()
            val x = u * (n - 1)
            val i = min(n - 2, x.toInt())
            val top = min(grip, h) - crest * (soft[i] + (soft[i + 1] - soft[i]) * (x - i))
            val f = r.nextFloat()
            val t = f * kotlin.math.sqrt(f) // 稜線の近くほど多い
            val a = (1f - min(1f, t * 1.15f)).pow(1.4f) * (.45f + .55f * r.nextFloat())
            if (a > .04f) {
                val k = min(levels - 1, (a * levels).toInt())
                at[k][cnt[k]++] = u * w
                at[k][cnt[k]++] = top + t * (h - top)
            }
        }
        val q = Paint().apply { strokeWidth = max(1f, d * .9f); strokeCap = Paint.Cap.SQUARE }
        for (k in 0 until levels) { q.alpha = (255 * (k + .6f) / levels).toInt(); c.drawPoints(at[k], 0, cnt[k], q) }
        return b
    }

    override fun onDraw(c: Canvas) {
        val x0 = paddingLeft.toFloat()
        val w = (width - paddingLeft - paddingRight).toFloat()
        val f = if (max > 0) progress / max.toFloat() else 0f
        val x = x0 + w * f
        val y = height / 2f
        when (style) {
            LINE -> {
                p.strokeWidth = d * 1.5f
                p.color = rest
                c.drawLine(x0, y, x0 + w, y, p)
                p.color = played
                p.strokeWidth = d * 2f
                c.drawLine(x0, y, x, y, p)
                c.drawCircle(x, y, d * 4f, p)
            }
            SAND -> {
                if (dotW != width) {
                    dotW = width
                    val r = java.util.Random(9)
                    // 左から順に並べておくと、流れた所までを1回で描ける
                    val xs = FloatArray(DOTS) { r.nextFloat() }.also { it.sort() }
                    for (i in 0 until DOTS) { dots[i * 2] = x0 + w * xs[i]; dots[i * 2 + 1] = (r.nextFloat() - .5f) * 7f * d }
                }
                var cut = 0
                while (cut < DOTS && dots[cut * 2] <= x) cut++
                c.save()
                c.translate(0f, y)
                p.strokeWidth = d * 1.1f
                p.color = played
                c.drawPoints(dots, 0, cut * 2, p)
                c.scale(1f, .4f) // まだの所は、細い筋
                p.color = rest
                c.drawPoints(dots, cut * 2, (DOTS - cut) * 2, p)
                c.restore()
                p.color = played
                c.drawCircle(x, y, d * 3.5f, p)
            }
            else -> {
                val b = sand ?: return
                if (shade == null) shade = LinearGradient(
                    0f, 0f, 0f, height * .6f, played, ScoreColors.mix(played, 0xFFF3E6D0.toInt(), .55f), Shader.TileMode.CLAMP
                )
                c.save()
                c.clipRect(0f, 0f, x, height.toFloat())
                p.shader = shade
                p.alpha = 235
                c.drawBitmap(b, 0f, 0f, p)
                p.shader = null
                c.restore()
                c.save()
                c.clipRect(x, 0f, width.toFloat(), height.toFloat())
                p.color = rest
                p.alpha = 150
                c.drawBitmap(b, 0f, 0f, p)
                c.restore()
                p.color = Color.WHITE
                p.strokeWidth = d
                c.drawLine(x, d * 2, x, min(grip, height).toFloat(), p)
            }
        }
    }
}

/** 4 円に集まる操作：最初の子（絵）と同じ中心の弧の上に、残りの子（ボタン）を並べる。縦は下側、横は右側 */
@SuppressLint("ViewConstructor")
class ArcStage(context: Context, private val side: Boolean) : ViewGroup(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private val d = resources.displayMetrics.density
    private val steps = floatArrayOf(-45f, -24f, 0f, 24f, 45f)
    var line = Color.GRAY
        set(v) { if (field != v) { field = v; invalidate() } }

    init { setWillNotDraw(false) }

    private fun size(w: Int, h: Int): Int =
        if (side) min(h.toFloat(), (w - 34 * d) / 1.095f).toInt() else min(w.toFloat(), (h - 34 * d) / 1.095f).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = max(1, size(w, h))
        for (i in 0 until childCount) {
            val k = getChildAt(i)
            val lp = k.layoutParams
            k.measure(
                MeasureSpec.makeMeasureSpec(if (i == 0) s else lp.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(if (i == 0) s else lp.height, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        val s = size(w, h).toFloat()
        val all = s * 1.095f + 34 * d
        val x = if (side) (w - all) / 2 + s / 2 else w / 2f
        val y = if (side) h / 2f else (h - all) / 2 + s / 2
        val far = s * .595f
        box.set(x - far, y - far, x + far, y + far)
        for (i in 0 until childCount) {
            val k = getChildAt(i)
            var kx = x; var ky = y
            if (i > 0) {
                // 縦では左から右へ、横では上から下へ
                val a = Math.toRadians((if (side) steps[i - 1] else 90f - steps[i - 1]).toDouble()).toFloat()
                kx += far * cos(a); ky += far * sin(a)
            }
            val kl = (kx - k.measuredWidth / 2f).roundToInt(); val kt = (ky - k.measuredHeight / 2f).roundToInt()
            k.layout(kl, kt, kl + k.measuredWidth, kt + k.measuredHeight)
        }
    }

    override fun onDraw(c: Canvas) {
        p.color = line
        p.strokeWidth = d
        // ボタンの所は線を切る
        for (i in 0 until steps.size - 1) {
            val from = steps[i] + if (i == 2) 10f else 8f
            val to = steps[i + 1] - if (i == 1) 10f else 8f
            c.drawArc(box, if (side) from else 90f - to, to - from, false, p)
        }
    }
}

/** 最初の子（絵）だけを、画面からはみ出す大きさで置く枠。大きさは縦画面なら幅、横画面なら高さの scale 倍 */
@SuppressLint("ViewConstructor")
class OffStage(context: Context, private val scale: Float, private val fx: Float, private val fy: Float, private val land: Boolean) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val s = ((if (land) measuredHeight else measuredWidth) * scale).toInt()
        getChildAt(0)?.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val k = getChildAt(0) ?: return
        val x = ((right - left) * fx - k.measuredWidth / 2f).roundToInt()
        val y = ((bottom - top) * fy - k.measuredHeight / 2f).roundToInt()
        k.layout(x, y, x + k.measuredWidth, y + k.measuredHeight)
    }
}

/** 6 すりガラスの操作盤：後ろの楽譜を小さく描いてぼかし、引き伸ばして敷く（1秒に15回まで） */
@SuppressLint("ViewConstructor")
class GlassPanel(context: Context, private val source: ScoreView, private val ground: Int) : LinearLayout(context) {
    private val d = resources.displayMetrics.density
    private val cell = 8f * d
    private var bmp: Bitmap? = null
    private var px = IntArray(0)
    private var tmp = IntArray(0)
    private var at = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = 0x2BFFFFFF }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val box = RectF()
    private val a = IntArray(2)
    private val b = IntArray(2)

    init {
        setWillNotDraw(false)
        source.watcher = { if (SystemClock.uptimeMillis() - at >= 66) postInvalidateOnAnimation() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        box.set(0f, 0f, w.toFloat(), h.toFloat())
        clip.rewind()
        clip.addRoundRect(box, 26 * d, 26 * d, Path.Direction.CW)
        sheen.shader = LinearGradient(0f, 0f, w * .5f, h.toFloat(), intArrayOf(0x2BFFFFFF, 0x12FFFFFF, 0x1AFFFFFF), null, Shader.TileMode.CLAMP)
        val bw = max(2, (w / cell).roundToInt()); val bh = max(2, (h / cell).roundToInt())
        bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        px = IntArray(bw * bh); tmp = IntArray(bw * bh)
        at = 0L
    }

    private fun shoot() {
        val m = bmp ?: return
        val now = SystemClock.uptimeMillis()
        if (at != 0L && now - at < 60) return
        at = now
        m.eraseColor(ground)
        val c = Canvas(m)
        c.scale(m.width / box.width(), m.height / box.height())
        getLocationInWindow(a)
        source.getLocationInWindow(b)
        c.translate((b[0] - a[0]).toFloat(), (b[1] - a[1]).toFloat())
        source.smear(c)
        m.getPixels(px, 0, m.width, 0, 0, m.width, m.height)
        repeat(2) { soften(px, tmp, m.width, m.height, 1, m.width); soften(tmp, px, m.height, m.width, m.width, 1) }
        m.setPixels(px, 0, m.width, 0, 0, m.width, m.height)
    }

    /** 5つずつの平均。step は並びの向き、row はとなりの列までの間かく */
    private fun soften(s: IntArray, o: IntArray, n: Int, rows: Int, step: Int, row: Int) {
        for (y in 0 until rows) for (x in 0 until n) {
            var r = 0; var g = 0; var l = 0
            for (k in -2..2) {
                val v = s[y * row + (x + k).coerceIn(0, n - 1) * step]
                r += v shr 16 and 255; g += v shr 8 and 255; l += v and 255
            }
            o[y * row + x * step] = Color.rgb(r / 5, g / 5, l / 5)
        }
    }

    override fun onDraw(c: Canvas) {
        shoot()
        c.save()
        c.clipPath(clip)
        bmp?.let { c.drawBitmap(it, null, box, p) }
        c.drawColor(0x40000000) // 上の文字が読めるように、少し沈める
        c.restore()
        c.drawRoundRect(box, 26 * d, 26 * d, sheen)
        c.drawRoundRect(box.left + d / 2, box.top + d / 2, box.right - d / 2, box.bottom - d / 2, 26 * d, 26 * d, edge)
    }
}
