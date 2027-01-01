package app.bgplayer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import java.nio.IntBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 「楽譜」の線にかけるフィルター（ぼかす・遠くに・すりガラス・リブガラス）。
 * 線を小さな絵に描いてから加工し、引き伸ばして出す。小さいので軽く、どの Android でも同じ見た目になる。
 */
class ScoreFilter {
    companion object {
        const val NONE = 0
        const val BLUR = 1
        const val FAR = 2
        const val FROST = 3
        const val RIB = 4
    }

    private var n = 0
    private var bmp: Bitmap? = null
    private var canvas = Canvas()
    private var px = IntArray(0)
    private var tmp = IntArray(0)
    private var shift = IntArray(0) // すりガラスの、点ごとのずれ（いつも同じなので、ちらつかない）
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()
    private val clip = Path()

    /** 線を描くための絵を用意する。side：画面での大きさ。返した Canvas には、画面と同じ座標で描ける */
    fun begin(kind: Int, width: Int, height: Int, side: Float): Canvas {
        val want = min(if (kind == RIB) 360 else 240, side.toInt()).coerceAtLeast(16)
        if (want != n) {
            n = want
            bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            px = IntArray(n * n)
            tmp = IntArray(n * n)
            val r = java.util.Random(3)
            shift = IntArray(n * n) { r.nextInt() }
        }
        bmp!!.eraseColor(0)
        canvas = Canvas(bmp!!)
        canvas.scale(n / side, n / side)
        canvas.translate(-(width - side) / 2f, -(height - side) / 2f)
        return canvas
    }

    /** ここまでに描いた線を、いっぺんに加工する。amount は 0〜1 */
    fun finish(kind: Int, amount: Float) {
        val unit = n / 240f
        when (kind) {
            BLUR -> work { blur(1f + amount * 9f * unit, 2); gain(1.15f + amount * .9f) }
            FROST -> work { blur(.8f + amount * 3.5f * unit, 1); scatter((1.5f + amount * 7f) * unit); gain(1.4f + amount * 1.8f) }
            RIB -> if (amount > .05f) work { blur(amount * 2.2f * unit, 1) }
        }
    }

    /** 「遠くに」：いま描いてある分を、ひとつ奥へ下げる（ぼかして薄くする）。奥の輪ほど何度もかかる */
    fun back(amount: Float) = work { blur(.7f + amount * 2.6f * n / 240f, 1); gain(.95f - amount * .3f) }

    private inline fun work(job: () -> Unit) {
        val b = bmp ?: return
        b.copyPixelsToBuffer(IntBuffer.wrap(px))
        job()
        b.copyPixelsFromBuffer(IntBuffer.wrap(px))
    }

    /** 平均をとってぼかす（横と縦を times 回ずつ） */
    private fun blur(radius: Float, times: Int) {
        val r = max(1, radius.roundToInt())
        repeat(times) { pass(px, tmp, r); pass(tmp, px, r) }
    }

    /** 横にぼかしながら、縦横を入れ替えて書く（2回かけると元の向きに戻る） */
    private fun pass(a: IntArray, o: IntArray, r: Int) {
        val k = 65536 / (2 * r + 1)
        for (y in 0 until n) {
            var c0 = 0; var c1 = 0; var c2 = 0; var c3 = 0
            val row = y * n
            for (x in 0 until min(r, n)) {
                val v = a[row + x]
                c0 += v and 255; c1 += (v ushr 8) and 255; c2 += (v ushr 16) and 255; c3 += v ushr 24
            }
            for (x in 0 until n) {
                if (x + r < n) {
                    val v = a[row + x + r]
                    c0 += v and 255; c1 += (v ushr 8) and 255; c2 += (v ushr 16) and 255; c3 += v ushr 24
                }
                if (x - r - 1 >= 0) {
                    val v = a[row + x - r - 1]
                    c0 -= v and 255; c1 -= (v ushr 8) and 255; c2 -= (v ushr 16) and 255; c3 -= v ushr 24
                }
                o[x * n + y] = ((c0 * k) ushr 16) or (((c1 * k) ushr 16) shl 8) or (((c2 * k) ushr 16) shl 16) or (((c3 * k) ushr 16) shl 24)
            }
        }
    }

    /** ぼかして薄まった分を濃くする（または薄くする）。色が不透明度を超えないようにそろえる */
    private fun gain(g: Float) {
        val k = (g * 256).toInt()
        for (i in px.indices) {
            val v = px[i]
            if (v == 0) continue
            val a = v ushr 24
            val q = if (a * k > 255 * 256) 255 * 256 / max(1, a) else k
            px[i] = (((v and 255) * q) shr 8) or ((((v ushr 8) and 255) * q shr 8) shl 8) or
                ((((v ushr 16) and 255) * q shr 8) shl 16) or ((a * q shr 8) shl 24)
        }
    }

    /** 点ごとに、近くの別の点の色を拾う（ざらざらしたガラス） */
    private fun scatter(amount: Float) {
        val w = max(1, (amount * 2).roundToInt()) + 1
        px.copyInto(tmp)
        for (y in 0 until n) for (x in 0 until n) {
            val s = shift[y * n + x]
            val u = (x + ((s and 0xFFFF) * w ushr 16) - w / 2).coerceIn(0, n - 1)
            val v = (y + ((s ushr 16) * w ushr 16) - w / 2).coerceIn(0, n - 1)
            px[y * n + x] = tmp[v * n + u]
        }
    }

    /** 加工した線を画面に出す。r は絵の半径。plate：ガラスの板（白っぽい円）も描くか。描かなければ背景は黒のまま */
    fun show(c: Canvas, kind: Int, amount: Float, cx: Float, cy: Float, side: Float, r: Float, plate: Boolean) {
        val b = bmp ?: return
        val x0 = cx - side / 2
        val y0 = cy - side / 2
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK // 絵の濃さはそのまま
        if (kind != RIB) {
            dst.set(x0, y0, x0 + side, y0 + side)
            c.drawBitmap(b, null, dst, paint)
            if (kind == FROST && plate) pane(c, cx, cy, r, .05f)
            return
        }
        // リブガラス：縦のすじ1本ごとに、まわりの景色を縮めて映す
        val cols = 34 - (amount * 18).toInt()
        val w = r * 2 / cols
        val scale = n / side
        c.save()
        clip.rewind()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(clip)
        for (i in 0 until cols) {
            val x = cx - r + w * i
            val mid = (x + w / 2 - x0) * scale
            val half = w * scale * (.9f + amount * 1.1f)
            src.set((mid - half).roundToInt().coerceIn(0, n - 1), 0, (mid + half).roundToInt().coerceIn(1, n), n)
            dst.set(x, y0, x + w + .5f, y0 + side)
            paint.color = Color.BLACK
            c.drawBitmap(b, src, dst, paint)
        }
        // すじの丸みの明るい所と暗い所
        if (plate) for (i in 0 until cols) {
            val x = cx - r + w * i
            val h = sqrt(max(0f, r * r - (x - cx) * (x - cx)))
            paint.color = 0x12FFFFFF
            c.drawRect(x + w * .12f, cy - h, x + w * .34f, cy + h, paint)
            paint.color = 0x2E000000
            c.drawRect(x + w * .86f, cy - h, x + w, cy + h, paint)
        }
        c.restore()
        if (plate) pane(c, cx, cy, r, .03f)
    }

    private var sheen: Shader? = null
    private var sheenKey = 0f

    /** ガラス板そのもの：うすい白、ななめの光、ふち */
    private fun pane(c: Canvas, cx: Float, cy: Float, r: Float, tint: Float) {
        val key = cx * 31 + cy * 7 + r
        if (sheen == null || sheenKey != key) {
            sheenKey = key
            sheen = LinearGradient(
                cx - r * .8f, cy - r * .8f, cx + r * .8f, cy + r * .8f,
                intArrayOf(0x24FFFFFF, 0x08FFFFFF, 0x00FFFFFF, 0x10FFFFFF), floatArrayOf(0f, .35f, .6f, 1f), Shader.TileMode.CLAMP
            )
        }
        paint.color = Color.argb((tint * 255).toInt(), 255, 255, 255)
        c.drawCircle(cx, cy, r, paint)
        paint.color = Color.BLACK
        paint.shader = sheen
        c.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, r * .005f)
        c.drawCircle(cx, cy, r - paint.strokeWidth, paint)
        paint.style = Paint.Style.FILL
        paint.shader = null
    }
}
