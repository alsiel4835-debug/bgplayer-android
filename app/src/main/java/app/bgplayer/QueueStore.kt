package app.bgplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * 「さっきまで聴いていたところ」を残す。アプリが閉じられても、次に開いたときに同じ曲・同じ位置から続けられる。
 * 曲の並びはファイル（queue.json）に、いまの曲と位置は小さな設定（"queue"）に分けて書く。
 * 位置は数秒おきに書くので、プレイリストなどが入っている大きな設定とは別にしてある。
 */
class QueueStore(private val c: Context, private val player: Player) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val sp = c.getSharedPreferences("queue", Context.MODE_PRIVATE)
    private val file = File(c.filesDir, "queue.json")
    private var closed = false

    private val tick = object : Runnable {
        override fun run() {
            savePosition()
            if (player.isPlaying) main.postDelayed(this, 5000)
        }
    }

    /** 前回の続きを、止まった状態で用意する。もう曲が入っていれば何もしない */
    fun restore() {
        val id = sp.getLong("id", -1L)
        val index = sp.getInt("index", 0)
        val pos = sp.getLong("pos", 0L)
        val shuffle = sp.getBoolean("shuffle", false)
        val repeat = sp.getInt("repeat", Player.REPEAT_MODE_ALL)
        io.execute {
            val items = ArrayList<MediaItem>()
            var at = -1
            try {
                if (!file.exists()) return@execute
                val arr = JSONArray(file.readText())
                val all = MusicLibrary.load(c)
                val byId = all.associateBy { it.id }
                val byName = all.associateBy { it.title + "|" + it.artist }
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("t") + "|" + o.optString("a")
                    // 番号が変わっていたら、曲名とアーティストで探し直す。消えた曲は飛ばす
                    val s = byId[o.getLong("s")]?.takeIf { it.title + "|" + it.artist == name } ?: byName[name] ?: continue
                    if (i == index && o.getLong("s") == id) at = items.size
                    items += s.toMediaItem()
                }
            } catch (e: Exception) {
                return@execute // 壊れていたら、何もない状態から始める
            }
            if (items.isEmpty()) return@execute
            main.post {
                if (closed || player.mediaItemCount > 0) return@post
                player.shuffleModeEnabled = shuffle
                player.repeatMode = repeat
                if (at >= 0) player.setMediaItems(items, at, pos) else player.setMediaItems(items, 0, 0L)
                player.prepare() // 再生はしない。ジャケットと曲の長さを出すため
            }
        }
    }

    private fun savePosition() {
        if (closed || player.mediaItemCount == 0) return
        sp.edit()
            .putLong("id", player.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L)
            .putInt("index", player.currentMediaItemIndex)
            .putLong("pos", player.currentPosition.coerceAtLeast(0L))
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .putInt("repeat", player.repeatMode)
            .apply()
    }

    /** サービスが終わる前（プレーヤーを片づける前）に呼ぶ */
    fun close() {
        savePosition()
        closed = true
        main.removeCallbacks(tick)
        io.shutdown() // 書きかけの分は最後まで書く
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (closed || reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED || player.mediaItemCount == 0) return
        val list = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        savePosition()
        io.execute {
            try {
                val arr = JSONArray()
                for (m in list) arr.put(
                    JSONObject().put("s", m.mediaId.toLongOrNull() ?: -1L)
                        .put("t", m.mediaMetadata.title?.toString() ?: "")
                        .put("a", m.mediaMetadata.artist?.toString() ?: "")
                )
                // 書いている途中で終わっても前の分が残るよう、別名で書いてから入れ替える
                val tmp = File(file.path + ".part")
                tmp.writeText(arr.toString())
                tmp.renameTo(file)
            } catch (e: Exception) {
                // 書けなくても再生は続ける
            }
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = savePosition()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) savePosition()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = savePosition()
    override fun onRepeatModeChanged(repeatMode: Int) = savePosition()
}
