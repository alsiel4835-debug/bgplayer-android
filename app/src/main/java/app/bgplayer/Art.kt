package app.bgplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import java.util.concurrent.Executors
import kotlin.math.min

/** ジャケット色版の背景に使う3色 */
class Tint(val bg: Int, val glow: Int, val sea: Int)

/** ジャケット画像がない曲に使う、夕焼けと海の絵の配色 */
class Scene(val sky: Int, val sun: Int, val sea: Int, val bg: Int, val glow: Int) {
    val tint get() = Tint(bg, glow, sea)
}

val SCENES = listOf(
    Scene(0xFFF6C89A.toInt(), 0xFFFF8A5C.toInt(), 0xFF1D8A8F.toInt(), 0xFF0C4A54.toInt(), 0xFFC4653F.toInt()),
    Scene(0xFFE8D5F2.toInt(), 0xFFB98EE8.toInt(), 0xFF5F6FC2.toInt(), 0xFF2F3770.toInt(), 0xFF8A5FC8.toInt()),
    Scene(0xFF24324F.toInt(), 0xFFF4EFDC.toInt(), 0xFF3A5A8A.toInt(), 0xFF1B2F4D.toInt(), 0xFF4A68A8.toInt()),
    Scene(0xFFFFE3A3.toInt(), 0xFFFF6B4A.toInt(), 0xFFE0A43A.toInt(), 0xFF6E4418.toInt(), 0xFFC44A2E.toInt()),
    Scene(0xFFD9F0E3.toInt(), 0xFFF2A7B8.toInt(), 0xFF4FA77C.toInt(), 0xFF234F3A.toInt(), 0xFFB0506A.toInt()),
    Scene(0xFFFDE2E4.toInt(), 0xFFE5577A.toInt(), 0xFF8F6BB5.toInt(), 0xFF3E2D5C.toInt(), 0xFFC4466A.toInt())
)

/** レコード版で、ジャケット画像がない曲のラベルの色 */
val DISC_COLORS = intArrayOf(
    0xFFFF4F2E.toInt(), 0xFFF2C14E.toInt(), 0xFF8FA8FF.toInt(),
    0xFF7CC6A4.toInt(), 0xFFE78FB3.toInt(), 0xFFC9A7FF.toInt()
)

private fun pick(seed: String, n: Int) = (seed.hashCode() and 0x7fffffff) % n
fun sceneIndex(seed: String) = pick(seed, SCENES.size)
fun discColor(seed: String) = DISC_COLORS[pick(seed, DISC_COLORS.size)]

object Art {
    const val RAW = 0
    const val CIRCLE = 1
    const val ROUNDED = 2
    /** ホームの大きい絵に使う、少し大きめの元のままの絵 */
    const val COVER = 3

    private val cache = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val missing = HashSet<Long>()
    private val scenes = HashMap<String, Bitmap>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    /** 曲のジャケットを小さく読み込む（終わったら cb を呼ぶ。画像がなければ null） */
    fun thumb(context: Context, song: Song, shape: Int, cb: (Bitmap?) -> Unit) {
        val key = song.id * 4 + shape
        cache.get(key)?.let { cb(it); return }
        if (synchronized(missing) { song.id in missing }) { cb(null); return }
        val app = context.applicationContext
        pool.execute {
            val raw = if (shape == COVER) loadThumb(app, song, 320)?.let { Jacket.clean(app, it, song.title, song.artist) }
            else cache.get(song.id * 4 + RAW) ?: loadThumb(app, song, 192)?.let { Jacket.clean(app, it, song.title, song.artist) }?.also { cache.put(song.id * 4 + RAW, it) }
            val out = when {
                raw == null -> null
                shape == CIRCLE -> circle(raw, 128)
                shape == ROUNDED -> rounded(Jacket.square(app, raw), 128, 0.16f)
                shape == COVER -> Jacket.square(app, raw)
                else -> raw
            }
            if (out != null) cache.put(key, out) else synchronized(missing) { missing.add(song.id) }
            main.post { cb(out) }
        }
    }

    /** 曲に入っている画像を、余白だけ取って、縦横比はそのままで読み込む（終わったら cb を呼ぶ。画像がなければ null） */
    fun embedded(context: Context, song: Song, px: Int, cb: (Bitmap?) -> Unit) {
        val app = context.applicationContext
        pool.execute {
            val b = try {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(app, song.uri)
                    r.embeddedPicture?.let { decodeScaled(it, px) }
                } finally {
                    r.release()
                }
            } catch (e: Exception) {
                null
            }?.let { Jacket.clean(app, it, song.title, song.artist) }
            if (b != null) Jacket.square(app, b) // すぐ出せるよう、ここで作っておく
            main.post { cb(b) }
        }
    }

    fun forget() {
        cache.evictAll()
        synchronized(missing) { missing.clear() }
    }

    private fun loadThumb(c: Context, s: Song, px: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return c.contentResolver.loadThumbnail(s.uri, Size(px, px), null)
            } catch (e: Exception) {
                // 下の方法で試す
            }
        }
        return try {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(c, s.uri)
                r.embeddedPicture?.let { decodeScaled(it, px) }
            } finally {
                r.release()
            }
        } catch (e: Exception) {
            null
        }
    }

    fun decodeScaled(d: ByteArray, px: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(d, 0, d.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= px && o.outHeight / (sample * 2) >= px) sample *= 2
        BitmapFactory.decodeByteArray(d, 0, d.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Exception) {
        null
    }

    /** 画像の真ん中の正方形の範囲 */
    fun centerSquare(b: Bitmap): Rect {
        val s = min(b.width, b.height)
        val l = (b.width - s) / 2
        val t = (b.height - s) / 2
        return Rect(l, t, l + s, t + s)
    }

    fun circle(b: Bitmap, px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawCircle(px / 2f, px / 2f, px / 2f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, centerSquare(b), Rect(0, 0, px, px), p)
        return out
    }

    fun rounded(b: Bitmap, px: Int, frac: Float): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val r = px * frac
        c.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), r, r, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, centerSquare(b), Rect(0, 0, px, px), p)
        return out
    }

    /** ジャケットがない曲用の、夕焼けと海の絵 */
    fun scene(index: Int, px: Int, roundFrac: Float = 0f): Bitmap {
        val k = "$index:$px:$roundFrac"
        synchronized(scenes) { scenes[k]?.let { return it } }
        val s = SCENES[index % SCENES.size]
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val w = px.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (roundFrac > 0f) {
            val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, w), w * roundFrac, w * roundFrac, Path.Direction.CW) }
            c.clipPath(clip)
        }
        c.drawColor(s.sky)
        p.color = s.sun
        c.drawCircle(w * 0.5f, w * 0.4f, w * 0.2f, p)
        val bands = floatArrayOf(0.58f, 0.7f, 0.82f)
        val colors = intArrayOf(s.sea, ColorUtils.blendARGB(s.sea, s.bg, 0.4f), ColorUtils.blendARGB(s.sea, s.bg, 0.75f))
        for (i in bands.indices) {
            val y = w * bands[i]
            val a = w * 0.025f
            val path = Path()
            path.moveTo(0f, y)
            var x = 0f
            val step = w / 4f
            var up = i % 2 == 0
            while (x < w) {
                path.quadTo(x + step / 2f, if (up) y - a else y + a, x + step, y)
                x += step
                up = !up
            }
            path.lineTo(w, w)
            path.lineTo(0f, w)
            path.close()
            p.color = colors[i]
            c.drawPath(path, p)
        }
        synchronized(scenes) { scenes[k] = b }
        return b
    }

    /** ジャケット画像から、背景に使う暗めの3色を取り出す（白い文字が読める明るさに抑える） */
    fun tintOf(b: Bitmap?, seed: String): Tint {
        if (b == null) return SCENES[sceneIndex(seed)].tint
        return try {
            val small = Bitmap.createScaledBitmap(b, 96, 96, true)
            val pal = Palette.from(small).generate()
            val dom = pal.getDominantColor(0xFF2F3770.toInt())
            val bgBase = pal.darkMutedSwatch?.rgb ?: pal.darkVibrantSwatch?.rgb ?: dom
            val glowBase = pal.vibrantSwatch?.rgb ?: pal.lightVibrantSwatch?.rgb ?: pal.mutedSwatch?.rgb ?: dom
            val seaBase = pal.mutedSwatch?.rgb ?: pal.darkVibrantSwatch?.rgb ?: dom
            Tint(capLum(bgBase, 0.05), capLum(glowBase, 0.18), capLum(seaBase, 0.12))
        } catch (e: Exception) {
            SCENES[sceneIndex(seed)].tint
        }
    }

    fun capLum(c: Int, max: Double): Int {
        var x = c or 0xFF000000.toInt()
        var i = 0
        while (ColorUtils.calculateLuminance(x) > max && i < 30) {
            x = ColorUtils.blendARGB(x, Color.BLACK, 0.12f)
            i++
        }
        return x
    }
}

/** レコード版の小さな盤（ラベルの色つき） */
class DiscDrawable(private val label: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val r = min(b.width(), b.height()) / 2f
        p.style = Paint.Style.FILL
        p.color = 0xFF101012.toInt()
        canvas.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * 0.035f
        p.color = 0xFF2A2730.toInt()
        canvas.drawCircle(cx, cy, r * 0.86f, p)
        canvas.drawCircle(cx, cy, r * 0.7f, p)
        p.style = Paint.Style.FILL
        p.color = label
        canvas.drawCircle(cx, cy, r * 0.42f, p)
        p.color = 0xFF17161A.toInt()
        canvas.drawCircle(cx, cy, r * 0.06f, p)
    }

    override fun setAlpha(alpha: Int) {
        p.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        p.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
