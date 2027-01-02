package app.bgplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 正方形でないジャケットの整え方。
 * ・真ん中に正方形の絵があって、まわりが余白（単色・ぼかし・黒帯） → 真ん中だけ切り出す
 * ・本物の横長（MV など） → 切らない。四角く出す所では、ぼかした同じ絵の上に置いて正方形にする（square）
 * 迷ったら「横長」にする（余白が残るだけで済み、絵が切れないので）。曲のファイルには触らない。
 */
object Jacket {
    const val AUTO = 0
    const val CUT = 1
    const val WIDE = 2
    val MODES = listOf("自動で見分ける", "真ん中を正方形に切り取る", "切らずに、まわりをぼかして正方形にする")

    private fun sp(c: Context) = c.getSharedPreferences("jackets", Context.MODE_PRIVATE)
    /** 曲ごとに選んだ出し方。曲名とアーティストで覚える */
    fun mode(c: Context, title: String, artist: String) = sp(c).getInt(PlayLog.key(title, artist), AUTO)
    fun setMode(c: Context, title: String, artist: String, m: Int) =
        sp(c).edit().apply { PlayLog.key(title, artist).let { if (m == AUTO) remove(it) else putInt(it, m) } }.apply()

    /** 曲に入っていた画像から、余白を取った絵を作る（横長の絵は横長のまま返す） */
    fun clean(c: Context, b: Bitmap?, title: String, artist: String): Bitmap? {
        if (b == null || !Prefs.fitJacket(c)) return b
        val r = when (mode(c, title, artist)) {
            WIDE -> return b
            CUT -> find(b).let { if (wide(it.width(), it.height())) middle(it) else it }
            else -> find(b)
        }
        if (r.width() == b.width && r.height() == b.height) return b
        return Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())
    }

    /** 正方形とは言えない縦横比か */
    private fun wide(w: Int, h: Int) = max(w, h) > min(w, h) * 1.12f

    private fun middle(r: Rect): Rect {
        val s = min(r.width(), r.height())
        val l = r.left + (r.width() - s) / 2
        val t = r.top + (r.height() - s) / 2
        return Rect(l, t, l + s, t + s)
    }

    // ───────── 見分ける

    /** 使う範囲を、元の画像の座標で返す */
    fun find(b: Bitmap): Rect {
        val k = min(1f, 320f / max(b.width, b.height))
        val w = max(1, (b.width * k).toInt())
        val h = max(1, (b.height * k).toInt())
        val whole = Rect(0, 0, b.width, b.height)
        if (min(w, h) < 40) return whole
        val small = if (k < 1f) Bitmap.createScaledBitmap(b, w, h, true) else b
        val g = Pixels(small)
        val r = bars(g)
        if (r.width() > r.height() * 1.12f) inner(g, r)?.let { r.set(it) }
        if (r.width() == w && r.height() == h) return whole
        // 切り口に余白が細く残らないよう、切った辺だけ1目盛り内側に入れる
        val sx = b.width / w.toFloat()
        val sy = b.height / h.toFloat()
        return Rect(
            if (r.left > 0) ((r.left + 1) * sx).toInt() else 0, if (r.top > 0) ((r.top + 1) * sy).toInt() else 0,
            if (r.right < w) ((r.right - 1) * sx).toInt() else b.width, if (r.bottom < h) ((r.bottom - 1) * sy).toInt() else b.height
        ).let { if (wide(it.width(), it.height())) it else middle(it) }
    }

    private class Pixels(b: Bitmap) {
        val w = b.width
        val h = b.height
        private val p = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        fun at(x: Int, y: Int) = p[y * w + x]
        fun dark(x: Int, y: Int) = at(x, y).let { max(Color.red(it), max(Color.green(it), Color.blue(it))) < 26 }
        /** 2点の色の差（0〜255） */
        fun gap(x: Int, y: Int, u: Int, v: Int): Int {
            val a = at(x, y)
            val b = at(u, v)
            return max(abs(Color.red(a) - Color.red(b)), max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))))
        }
    }

    /** 上下・左右の黒帯を除いた範囲。両側に同じ太さであり、すぐ内側から絵が始まるものだけ */
    private fun bars(g: Pixels): Rect {
        val r = Rect(0, 0, g.w, g.h)
        fun row(y: Int): Float = (r.left until r.right).count { g.dark(it, y) } / r.width().toFloat()
        fun col(x: Int): Float = (r.top until r.bottom).count { g.dark(x, it) } / r.height().toFloat()
        fun side(n: Int, line: (Int) -> Float): Pair<Int, Int>? {
            var a = 0
            while (a < n * .45f && line(a) >= .98f) a++
            var z = 0
            while (z < n * .45f && line(n - 1 - z) >= .98f) z++
            if (min(a, z) < n * .03f || abs(a - z) > n * .02f + 1) return null
            // 帯のすぐ内側（にじみを飛ばす）が、ほとんど黒くないこと。黒い背景の絵を切らないため
            if (line(min(n - 1, a + 2)) > .45f || line(max(0, n - 3 - z)) > .45f) return null
            return a to z
        }
        side(g.h, ::row)?.let { (a, z) ->
            val rest = g.w / (g.h - a - z).toFloat()
            // 正方形の絵は、中身がよくある横長の比率のときだけ（黒い縁のついたデザインを切らない）
            if (wide(g.w, g.h) || rest in 1.28f..1.4f || rest in 1.6f..2.5f) { r.top = a; r.bottom = g.h - z }
        }
        if (g.w > g.h * 1.12f) side(g.w, ::col)?.let { (a, z) ->
            if (g.w - a - z >= r.height() * .9f) { r.left = a; r.right = g.w - z }
        }
        return r
    }

    /** 横長の範囲 r の真ん中にある、正方形の絵。なければ null */
    private fun inner(g: Pixels, r: Rect): Rect? {
        val h = r.height()
        val full = middle(r)
        // 外側がまったくの単色なら、切ってもなくなるのは地の色だけ
        if (flat(g, r.left, full.left - 2, r) && flat(g, full.right + 2, r.right, r)) return full
        val cx = (r.left + r.right) / 2
        val cy = (r.top + r.bottom) / 2
        // 外側がぼかした絵のとき：なめらかで、正方形の4辺（高さいっぱいなら左右だけ）に、はっきりした境目がある
        for (s in h downTo (h * .6f).toInt()) {
            val tall = s >= h * .97f
            val l = cx - s / 2
            val q = Rect(l, if (tall) r.top else cy - s / 2, l + s, if (tall) r.bottom else cy - s / 2 + s)
            if (q.left - r.left < 6) continue
            val sides = listOf(edge(g, q.left, q, false), edge(g, q.right, q, false)) +
                if (tall) emptyList() else listOf(edge(g, q.top, q, true), edge(g, q.bottom, q, true))
            if (sides.any { it < .3f }) continue
            val out = max(rough(g, r.left, q.left - 3, r), rough(g, q.right + 3, r.right, r))
            // 境目が弱い（色が近い）ときは、外側がずっとなめらかなときだけ
            if (out > if (sides.min() >= .6f) 3.2f else 1.6f) continue
            return if (tall) full.apply { offsetTo(l, top); right = min(right, r.right) } else q
        }
        return null
    }

    private fun flat(g: Pixels, x0: Int, x1: Int, r: Rect): Boolean {
        if (x1 - x0 < 3) return false
        val my = (r.top + r.bottom) / 2
        val mx = (x0 + x1) / 2
        var n = 0
        var off = 0
        for (y in r.top + 1 until r.bottom - 1 step 2) for (x in x0 until x1) { n++; if (g.gap(x, y, mx, my) > 10) off++ }
        return off < n * .01f
    }

    /** となりどうしの色の差の平均。ぼかした絵は小さく、ふつうの絵は大きい */
    private fun rough(g: Pixels, x0: Int, x1: Int, r: Rect): Float {
        var n = 0
        var sum = 0
        for (y in r.top + 1 until r.bottom - 2 step 2) for (x in x0 + 1 until x1 - 1) { n++; sum += max(g.gap(x, y, x + 1, y), g.gap(x, y, x, y + 1)) }
        return if (n == 0) 99f else sum / n.toFloat()
    }

    /** 線（row なら横線、でなければ縦線）をまたいで色が変わる所の割合。すぐ隣でも同じように変わっていれば、境目ではないので 0 */
    private fun edge(g: Pixels, at: Int, q: Rect, row: Boolean): Float {
        val a = if (row) q.left else q.top
        val z = if (row) q.right else q.bottom
        val end = if (row) g.h else g.w
        if (at < 9 || at + 9 >= end) return 0f
        fun part(k: Int) = (a + 1 until z - 1).count {
            (if (row) g.gap(it, k - 2, it, k + 1) else g.gap(k - 2, it, k + 1, it)) > 14
        } / (z - a - 2f)
        val v = part(at)
        // 弱い境目は、外側の隣より、はっきり多いこと
        if (v < .6f && part(if (at < (if (row) g.h else g.w) / 2) at - 6 else at + 6) > v * .25f) return 0f
        return v
    }

    // ───────── 正方形に広げる

    private val made = WeakHashMap<Bitmap, Bitmap>()

    /** 横長・縦長の絵を、ぼかして暗くした同じ絵の上に切らずに置いて、正方形にする。ほぼ正方形なら、そのまま返す */
    fun square(c: Context, b: Bitmap): Bitmap {
        if (!wide(b.width, b.height) || !Prefs.fitJacket(c)) return b
        synchronized(made) { made[b] }?.let { return it }
        val s = min(900, max(b.width, b.height))
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val all = Rect(0, 0, s, s)
        cv.drawBitmap(haze(b), null, all, p)
        cv.drawColor(0x47000000)
        val k = s / max(b.width, b.height).toFloat()
        val w = b.width * k
        val h = b.height * k
        val box = RectF((s - w) / 2, (s - h) / 2, (s + w) / 2, (s + h) / 2)
        val n = cv.saveLayer(box, null)
        cv.drawBitmap(b, null, box, p)
        // 余った側のふちだけ、少し溶かしてなじませる
        val f = .035f
        val m = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            val cols = intArrayOf(0, Color.BLACK, Color.BLACK, 0)
            val at = floatArrayOf(0f, f, 1 - f, 1f)
            shader = if (w >= h) LinearGradient(0f, box.top, 0f, box.bottom, cols, at, Shader.TileMode.CLAMP)
            else LinearGradient(box.left, 0f, box.right, 0f, cols, at, Shader.TileMode.CLAMP)
        }
        cv.drawRect(box, m)
        cv.restoreToCount(n)
        synchronized(made) { made[b] = out }
        return out
    }

    /** 真ん中の正方形を小さくして、ぼかした絵（引き伸ばして使う） */
    private fun haze(b: Bitmap): Bitmap {
        val n = 48
        val s = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val q = middle(Rect(0, 0, b.width, b.height))
        // 一度に縮めるとざらつくので、半分の大きさを経由する
        val mid = Bitmap.createBitmap(n * 4, n * 4, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        Canvas(mid).drawBitmap(b, q, Rect(0, 0, n * 4, n * 4), p)
        val half = Bitmap.createScaledBitmap(mid, n * 2, n * 2, true)
        Canvas(s).drawBitmap(half, null, Rect(0, 0, n, n), p)
        var a = IntArray(n * n).also { s.getPixels(it, 0, n, 0, 0, n, n) }
        repeat(3) { a = blur(blur(a, n, 1, n), n, n, 1) }
        s.setPixels(a, 0, n, 0, 0, n, n)
        return Bitmap.createScaledBitmap(s, n * 4, n * 4, true)
    }

    private fun blur(a: IntArray, n: Int, step: Int, line: Int): IntArray {
        val out = IntArray(a.size)
        val w = 3
        for (i in 0 until n) for (j in 0 until n) {
            var r = 0
            var g = 0
            var b = 0
            for (d in -w..w) {
                val c = a[i * line + (j + d).coerceIn(0, n - 1) * step]
                r += Color.red(c); g += Color.green(c); b += Color.blue(c)
            }
            out[i * line + j * step] = Color.rgb(r / (2 * w + 1), g / (2 * w + 1), b / (2 * w + 1))
        }
        return out
    }
}
