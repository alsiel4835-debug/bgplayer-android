package app.bgplayer

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.media3.common.MediaMetadata

/** 再生中の曲のジャケットを、ロック画面の壁紙にする */
object WallpaperHelper {
    @Volatile
    private var lastKey = 0

    fun apply(context: Context, meta: MediaMetadata, force: Boolean = false) {
        if (!Prefs.wallpaper(context)) return
        // プレイリストに絵が付いているときは、ジャケットの代わりにその絵を使う
        val pic = Scenery.current(context)
        val data = meta.artworkData
        if (pic == null && data == null) return
        val key = pic?.key?.hashCode() ?: data.contentHashCode()
        if (!force && key == lastKey) return
        lastKey = key
        val app = context.applicationContext
        Thread {
            try {
                val art = pic?.bitmap(900)
                    ?: data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        ?.let { Jacket.clean(app, it, "${meta.title ?: ""}", "${meta.artist ?: ""}") }?.let { Jacket.square(app, it) }
                    ?: return@Thread
                val dm = app.resources.displayMetrics
                val w = dm.widthPixels
                val h = dm.heightPixels
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(Color.rgb(18, 16, 20))
                val size = w * 0.82f
                val left = (w - size) / 2f
                val top = h * 0.56f - size / 2f
                // 正方形でないジャケットは、つぶさない（余白は切り、横長の絵はまわりをぼかして正方形にしてある。その設定がオフなら真ん中を切り取る）
                canvas.drawBitmap(art, Art.centerSquare(art), RectF(left, top, left + size, top + size), Paint(Paint.FILTER_BITMAP_FLAG))
                WallpaperManager.getInstance(app).setBitmap(out, null, true, WallpaperManager.FLAG_LOCK)
            } catch (e: Exception) {
                // 壁紙を変えられない端末では何もしない
            }
        }.start()
    }
}
