package app.bgplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** 1曲を聴いた回数と、最後に聴いた時刻（ミリ秒） */
class Plays(val count: Int, val last: Long)

/**
 * 聴いた記録。「ホーム」の「最近聴いた曲」「よく聴く曲」などに使う。この端末の中だけに残る。
 * 曲の番号は入れ直すと変わるので、曲名とアーティストで覚える。
 */
object PlayLog {
    private fun sp(c: Context) = c.getSharedPreferences("plays", Context.MODE_PRIVATE)
    fun key(title: String, artist: String) = "$title|$artist"

    fun all(c: Context): Map<String, Plays> {
        val out = HashMap<String, Plays>()
        for ((k, v) in sp(c).all) {
            val p = (v as? String)?.split(",") ?: continue
            out[k] = Plays(p[0].toIntOrNull() ?: continue, p.getOrNull(1)?.toLongOrNull() ?: 0L)
        }
        return out
    }

    fun add(c: Context, title: String, artist: String, now: Long = System.currentTimeMillis()) {
        val k = key(title, artist)
        val n = sp(c).getString(k, null)?.substringBefore(",")?.toIntOrNull() ?: 0
        sp(c).edit().putString(k, "${n + 1},$now").apply()
    }
}

/** 流れている曲を見張り、30秒（短い曲は半分）聴いたら1回と数える */
class PlayCounter(private val c: Context, private val player: Player) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private var heard = 0L
    private var counted = false

    private val tick = object : Runnable {
        override fun run() {
            if (!player.isPlaying) return
            heard += STEP
            val m = player.currentMediaItem?.mediaMetadata // 曲の中の情報ではなく、一覧と同じ名前で覚える
            val need = if (player.duration > 0) minOf(30_000L, player.duration / 2) else 30_000L
            val title = m?.title?.toString() ?: ""
            if (!counted && title.isNotEmpty() && heard >= need) {
                counted = true
                PlayLog.add(c, title, m?.artist?.toString() ?: "")
            }
            main.postDelayed(this, STEP)
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        main.removeCallbacks(tick)
        if (isPlaying) main.postDelayed(tick, STEP)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        heard = 0L
        counted = false
    }

    fun close() = main.removeCallbacks(tick)

    private companion object { const val STEP = 2000L }
}
