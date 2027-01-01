package app.bgplayer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.ColorUtils
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** 「楽譜」の線の色を、ジャケットから選ぶ */
object ScoreColors {
    /** 黒い紙 */
    const val PAPER = 0xFF232121.toInt()
    /** 白い紙（背景の案「白い紙に墨」） */
    const val LIGHT = 0xFFECE5D8.toInt()
    /** 「主役」以外の線 */
    const val GREY = 0xFF77736D.toInt()

    class Area(val color: Int, val part: Float)

    private val areaCache = object : LinkedHashMap<Bitmap, List<Area>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Bitmap, List<Area>>?) = size > 6
    }

    fun mix(a: Int, b: Int, t: Float) = ColorUtils.blendARGB(a, b, t.coerceIn(0f, 1f))
    private fun sat(c: Int): Int {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return max(r, max(g, b)) - min(r, min(g, b))
    }
    private fun vivid(c: Int) = sat(c) / 255f * 1.5f + ColorUtils.calculateLuminance(c).toFloat()

    private fun lab(c: Int): FloatArray {
        fun l(v: Int): Double { val x = v / 255.0; return if (x <= .04045) x / 12.92 else ((x + .055) / 1.055).pow(2.4) }
        val r = l(Color.red(c)); val g = l(Color.green(c)); val b = l(Color.blue(c))
        val x = cbrt(.4122 * r + .5363 * g + .0515 * b)
        val y = cbrt(.2119 * r + .6807 * g + .1074 * b)
        val z = cbrt(.0883 * r + .2817 * g + .63 * b)
        return floatArrayOf(
            (.2105 * x + .7936 * y - .0041 * z).toFloat(),
            (1.978 * x - 2.4286 * y + .4506 * z).toFloat(),
            (.0259 * x + .7828 * y - .8087 * z).toFloat()
        )
    }

    /** 色の離れぐあい（明るさより、色みの違いを重く見る） */
    private fun gap(a: FloatArray, b: FloatArray): Float {
        val l = (a[0] - b[0]) * .7f; val u = (a[1] - b[1]) * 2.4f; val v = (a[2] - b[2]) * 2.4f
        return sqrt(l * l + u * u + v * v)
    }

    /** 占める面積の大きい順の色。似た色は1つにまとめる */
    fun areas(art: Bitmap): List<Area> = areaCache.getOrPut(art) {
        val n = 64
        val small = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        // いちど小さくしてから、真ん中の正方形を写す（大きな絵から直接だと、色の割合が点の拾い方に左右される）
        val h = max(1, n * 2 * art.height / max(1, art.width))
        val mid = Bitmap.createScaledBitmap(art, n * 2, h, true)
        Canvas(small).drawBitmap(mid, Art.centerSquare(mid), Rect(0, 0, n, n), Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(n * n)
        small.getPixels(px, 0, n, 0, 0, n, n)
        val box = HashMap<Int, IntArray>()
        for (c in px) {
            val k = (Color.red(c) shr 4 shl 8) or (Color.green(c) shr 4 shl 4) or (Color.blue(c) shr 4)
            val e = box.getOrPut(k) { IntArray(4) }
            e[0]++; e[1] += Color.red(c); e[2] += Color.green(c); e[3] += Color.blue(c)
        }
        class G(var n: Int, val c: Int, val l: FloatArray)
        val out = ArrayList<G>()
        for (e in box.values.sortedByDescending { it[0] }) {
            val c = Color.rgb(e[1] / e[0], e[2] / e[0], e[3] / e[0])
            val l = lab(c)
            val near = out.minByOrNull { gap(it.l, l) }
            if (near != null && gap(near.l, l) < .085f) near.n += e[0] else out.add(G(e[0], c, l))
        }
        out.sortedByDescending { it.n }.map { Area(it.c, it.n / (n * n).toFloat()) }.filter { it.part > .012f }
    }

    /** 黒い紙の上で見えるまで、色みを保って明るくする */
    private fun lift(c: Int, light: Boolean = false): Int {
        if (light) { // 白い紙の上では、逆に暗くする
            var x = c
            var n = 0
            while (n++ < 24 && ColorUtils.calculateContrast(x, LIGHT) < 3.2) x = Color.rgb(Color.red(x) * 23 / 25, Color.green(x) * 23 / 25, Color.blue(x) * 23 / 25)
            return x
        }
        val v = floatArrayOf(Color.red(c).toFloat(), Color.green(c).toFloat(), Color.blue(c).toFloat())
        fun out() = Color.rgb(v[0].toInt().coerceIn(0, 255), v[1].toInt().coerceIn(0, 255), v[2].toInt().coerceIn(0, 255))
        var i = 0
        while (i++ < 14 && ColorUtils.calculateContrast(out(), PAPER) < 3.2) {
            val up = max(v[0], max(v[1], v[2])) < 240f
            for (k in 0..2) v[k] = if (up) min(255f, v[k] * 1.14f + 3f) else v[k] + (255f - v[k]) * .13f
        }
        return out()
    }

    /** n 色を選ぶ。byArea なら面積の順、そうでなければ鮮やかな順 */
    fun palette(art: Bitmap, n: Int, byArea: Boolean, light: Boolean = false): IntArray {
        val all = areas(art)
        val from = if (byArea) all else all.sortedByDescending { vivid(lift(it.color, light)) + sqrt(it.part) * .4f }
        val o = ArrayList<Int>()
        for (a in from) {
            val c = lift(a.color, light)
            if (o.none { gap(lab(it), lab(c)) < .085f }) o.add(c)
        }
        if (o.isEmpty()) o.add(if (light) 0xFF4A433C.toInt() else 0xFFD8D2C6.toInt())
        var i = 0
        while (o.size < n && i < 5) { o.add(mix(o[i % o.size], if (i % 2 == 1) (if (light) Color.BLACK else Color.WHITE) else 0xFF8A8580.toInt(), .5f)); i++ }
        return IntArray(n) { o[it % o.size] }
    }

    /** 役割が決まっている3色：鮮やかで明るい順。最後の1色は沈ませる */
    fun trio(art: Bitmap, byArea: Boolean, light: Boolean = false): IntArray {
        val q = palette(art, 3, byArea, light).sortedByDescending { vivid(it) }
        return intArrayOf(q[0], q[1], mix(q[2], if (light) LIGHT else PAPER, .38f))
    }
}
