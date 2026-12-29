package app.bgplayer

import android.app.PendingIntent
import android.content.Intent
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

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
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
                player.prepare()
                player.play()
            }
        })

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
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
