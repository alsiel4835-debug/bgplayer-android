package app.bgplayer

import android.app.Activity
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** 再生サービスにつながって、画面を最新の状態に保つ画面の共通部分 */
abstract class ControllerActivity : Activity() {
    private var future: ListenableFuture<MediaController>? = null
    protected var controller: MediaController? = null
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh()
        }
    }
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            onTick()
            ticker.postDelayed(this, 500)
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener({
            try {
                val c = f.get()
                controller = c
                c.addListener(listener)
                refresh()
            } catch (e: Exception) {
                // つながらなかった場合は何もしない
            }
        }, ContextCompat.getMainExecutor(this))
        ticker.post(tick)
    }

    override fun onStop() {
        ticker.removeCallbacks(tick)
        controller?.removeListener(listener)
        controller = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
        super.onStop()
    }

    abstract fun refresh()
    open fun onTick() {}

    protected fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    /**
     * 次の曲へ。並びの最後の曲のときは最初の曲に戻る。
     * 最後まで流れて止まった（終了した）ときや、エラーで止まったときも、ここから再生し直す。
     */
    protected fun skipNext() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val stuck = c.playbackState == Player.STATE_ENDED || c.playbackState == Player.STATE_IDLE
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
        else c.seekToDefaultPosition(c.currentTimeline.getFirstWindowIndex(c.shuffleModeEnabled).coerceAtLeast(0))
        if (stuck) {
            c.prepare()
            c.play()
        }
    }

    /** 前の曲へ（曲の途中なら頭に戻る）。止まってしまっていたら再生し直す */
    protected fun skipPrev() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val stuck = c.playbackState == Player.STATE_ENDED || c.playbackState == Player.STATE_IDLE
        c.seekToPrevious()
        if (stuck) {
            c.prepare()
            c.play()
        }
    }

    /** ジャケットのスワイプ用：曲の途中でも、頭には戻らず必ず1つ前の曲へ。最初の曲のときは最後の曲へ */
    protected fun skipPrevSong() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val stuck = c.playbackState == Player.STATE_ENDED || c.playbackState == Player.STATE_IDLE
        if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem()
        else c.seekToDefaultPosition(c.currentTimeline.getLastWindowIndex(c.shuffleModeEnabled).coerceAtLeast(0))
        if (stuck) {
            c.prepare()
            c.play()
        }
    }

    protected fun artwork(): Bitmap? {
        val d = controller?.mediaMetadata?.artworkData ?: return null
        return try {
            BitmapFactory.decodeByteArray(d, 0, d.size)
        } catch (e: Exception) {
            null
        }
    }

    protected fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    protected fun fmt(ms: Long): String {
        if (ms <= 0) return "0:00"
        val s = ms / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    companion object {
        val BG = 0xFF121014.toInt()
        val INK = 0xFFF3EEF0.toInt()
        val MUTE = 0xFFA99FA6.toInt()
        val ACCENT = 0xFFFF4F2E.toInt()
    }
}
