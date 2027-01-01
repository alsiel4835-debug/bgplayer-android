package app.bgplayer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * バックグラウンド再生の本体。
 * Androidに「音楽を再生中のアプリ」として登録されるので、画面ロック中や別アプリ使用中も止まらず、
 * 通知欄・ロック画面・Bluetoothイヤホンのボタンから操作できる。
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var store: QueueStore? = null
    private var counter: PlayCounter? = null

    // 画面が消えたら、次につけたときに見えるよう、ロック画面の上に分割の画面を出しておく（設定がオンのとき）
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!Prefs.lockAuto(this@PlaybackService)) return
            val p = session?.player ?: return
            Pomodoro.load(this@PlaybackService)
            // ホーム画面にしているときは、止まっていても出す
            if (!p.isPlaying && !Pomodoro.running && !HomeMode.isDefault(this@PlaybackService)) return
            try {
                startActivity(
                    Intent(this@PlaybackService, LockPlayerActivity::class.java)
                        .putExtra(LockPlayerActivity.EXTRA_KEEP, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            } catch (e: Exception) {
                // 出せなかったときは、いつものロック画面のまま
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 流れる音を「楽譜」の絵に使えるよう、出口に写し取りを挟んだ部品（TapRenderers）で作る
        val player = ExoPlayer.Builder(this, TapRenderers(this))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        // 並びの最後まで流れたら、最初に戻って流し続ける（リピートのボタンで変えられる）
        player.repeatMode = Player.REPEAT_MODE_ALL

        player.addListener(object : Player.Listener {
            private var errors = 0

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                WallpaperHelper.apply(this@PlaybackService, mediaMetadata)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) errors = 0
            }

            // 読めない曲（消えたファイルなど）に当たったら、止まったままにせず次の曲へ進む
            override fun onPlayerError(error: PlaybackException) {
                errors++
                val n = player.mediaItemCount
                if (n <= 1 || errors > n) return
                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                else player.seekToDefaultPosition(player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled).coerceAtLeast(0))
                player.prepare() // 流していたなら、そのまま次の曲が流れる（止まっていたなら、止まったまま）
            }
        })

        counter = PlayCounter(this, player).also { player.addListener(it) }

        // 前に閉じたときの続きを用意する（流し始めはしない）
        store = QueueStore(this, player).also {
            player.addListener(it)
            it.restore()
        }

        // 通知（ロック画面のものも含む）をタップすると、ロック画面用の大きな操作画面を開く
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, LockPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .build()
        ContextCompat.registerReceiver(
            this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        counter?.close()
        store?.close()
        store = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
