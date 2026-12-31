package app.bgplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlin.math.max

/**
 * ポモドーロの時間を見張るサービス。
 * 動いているあいだは通知に残り時間を出し、時間が来たら作業／休憩を切り替えて、
 * それぞれの設定どおりに BGプレーヤーの曲・音量を切り替える（音量はゆっくり変える）。
 */
class TimerService : Service() {
    companion object {
        var alive = false
            private set
        const val ACTION_SYNC = "app.bgplayer.timer.SYNC"
        const val ACTION_PAUSE = "app.bgplayer.timer.PAUSE"
        const val ACTION_SKIP = "app.bgplayer.timer.SKIP"
        const val EXTRA_MUSIC = "music"

        /**
         * 曲の扱い：start＝タイマーを始めた（曲が流れていればそのまま）／phase＝作業と休憩が切り替わった／
         * resume＝続きを再生／pause＝止める／restore＝止めて音量を元に戻す
         */
        const val M_START = "start"
        const val M_PHASE = "phase"
        const val M_RESUME = "resume"
        const val M_PAUSE = "pause"
        const val M_RESTORE = "restore"
        const val M_NONE = "none"

        private const val CH_RUN = "pomo_run"
        private const val CH_END = "pomo_end"
        private const val ID_RUN = 41
        private const val ID_END = 42

        /** 画面からの操作のあとに呼ぶ。タイマーが動いていればサービスを起こし、止まっていれば知らせるだけ */
        fun sync(c: Context, music: String) {
            val i = Intent(c, TimerService::class.java).setAction(ACTION_SYNC).putExtra(EXTRA_MUSIC, music)
            try {
                if (Pomodoro.running) ContextCompat.startForegroundService(c, i)
                else if (alive) c.startService(i)
            } catch (e: Exception) {
                // 起こせなかったときは何もしない
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var controller: MediaController? = null
    private var connecting = false
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var fadeToken = 0
    private val endTask = Runnable { onPhaseEnd() }
    private val stopTask = Runnable { if (!Pomodoro.running) stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        alive = true
        channels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Pomodoro.load(this)
        var music = M_NONE
        when (intent?.action) {
            ACTION_PAUSE -> { Pomodoro.pause(this); music = M_PAUSE }
            ACTION_SKIP -> { Pomodoro.advance(this, completed = false, keepRunning = Pomodoro.running); music = M_PHASE }
            ACTION_SYNC -> music = intent.getStringExtra(EXTRA_MUSIC) ?: M_NONE
            null -> {
                // アプリが終了させられたあとに再起動した：時間が過ぎていれば次へ進める
                if (Pomodoro.running && Pomodoro.remaining(this) <= 0L) {
                    onPhaseEnd()
                    return START_STICKY
                }
            }
        }
        update()
        doMusic(music)
        return START_STICKY
    }

    /** 動いているかどうかに合わせて、通知・見張り・画面OFF中の目覚ましを整える */
    private fun update() {
        main.removeCallbacks(endTask)
        main.removeCallbacks(stopTask)
        if (Pomodoro.running) {
            goForeground()
            val left = Pomodoro.remaining(this)
            main.postDelayed(endTask, max(0L, left))
            holdWake(left + 60_000L)
        } else {
            releaseWake()
            stopForeground(STOP_FOREGROUND_REMOVE)
            // 曲の切り替え（ゆっくり音量を下げるなど）が終わってから止める
            main.postDelayed(stopTask, 4000)
        }
    }

    private fun onPhaseEnd() {
        val was = Pomodoro.phase
        Pomodoro.advance(this, completed = true, keepRunning = Pomodoro.auto(this))
        if (Pomodoro.alert(this)) alertEnd(was)
        update()
        doMusic(if (Pomodoro.running) M_PHASE else M_PAUSE)
    }

    // ───── 通知

    private fun channels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_RUN, "タイマー（動作中）", NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_END, "タイマー（時間になったとき）", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
        })
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 7,
        Intent(this, MainActivity::class.java).putExtra("tab", "TIMER").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun action(a: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, TimerService::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun runningNotification(): Notification {
        val p = Pomodoro.phase
        val n = Pomodoro.cycle + (if (p == Pomodoro.Phase.WORK) 1 else 0)
        return NotificationCompat.Builder(this, CH_RUN)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("${p.label}中")
            .setContentText(if (p == Pomodoro.Phase.WORK) "${Pomodoro.cycles(this)}回中 ${n}回目" else "ひと休みしましょう")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(Pomodoro.endAt())
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(openApp())
            .addAction(0, "一時停止", action(ACTION_PAUSE, 1))
            .addAction(0, "次へ", action(ACTION_SKIP, 2))
            .build()
    }

    private fun goForeground() {
        val n = runningNotification()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID_RUN, n)
        } catch (e: Exception) {
            // 裏から再起動されたときなど、通知を出せない場合は時間の見張りだけ続ける
        }
    }

    private fun alertEnd(was: Pomodoro.Phase) {
        val next = Pomodoro.phase
        val title = if (was == Pomodoro.Phase.WORK) "${next.label}の時間です" else "作業の時間です"
        val text = "${next.label} ${Pomodoro.minutes(this, next)}分" + if (Pomodoro.running) "を始めました" else "（開始を押すと始まります）"
        val n = NotificationCompat.Builder(this, CH_END)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openApp())
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(ID_END, n)
        } catch (e: SecurityException) {
            // 通知が許可されていない
        }
    }

    // ───── 画面OFF中も時間どおりに動くように

    private fun holdWake(ms: Long) {
        val pm = getSystemService(PowerManager::class.java)
        if (wake == null) wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bgplayer:pomodoro").apply { setReferenceCounted(false) }
        wake?.acquire(ms)
    }

    private fun releaseWake() {
        wake?.let { if (it.isHeld) it.release() }
    }

    // ───── 曲の切り替え

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let { block(it); return }
        pending += block
        if (connecting) return
        connecting = true
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        f.addListener({
            connecting = false
            try {
                val c = f.get()
                controller = c
                val list = ArrayList(pending)
                pending.clear()
                list.forEach { it(c) }
            } catch (e: Exception) {
                pending.clear()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** 音量を ms ミリ秒かけて target へ。終わったら then を呼ぶ */
    private fun fadeTo(c: MediaController, target: Float, ms: Long, then: (() -> Unit)? = null) {
        val token = ++fadeToken
        val start = c.volume
        val steps = max(1L, ms / 50L).toInt()
        for (k in 1..steps) {
            main.postDelayed({
                if (token != fadeToken) return@postDelayed
                c.volume = start + (target - start) * k / steps
                if (k == steps) then?.invoke()
            }, 50L * k)
        }
    }

    private fun doMusic(kind: String) {
        if (Lab.separate(this)) return // 「別々に動く」：タイマーは曲に触らない
        when (kind) {
            M_START -> {
                val m = Pomodoro.music(this, Pomodoro.phase)
                if (m.src == "none") {
                    doMusic(M_PAUSE)
                    return
                }
                withController { c ->
                    // もう曲が流れていれば、別の曲には変えずにそのまま流す（音量だけ合わせる）。
                    // 自分で選んだ曲が一時停止しているときも、その曲から続けて流す
                    if (c.isPlaying && c.mediaItemCount > 0) fadeTo(c, m.volume / 100f, 1200)
                    else if (c.mediaItemCount > 0 && Prefs.queueKey(this).isEmpty()) {
                        c.volume = 0f
                        c.play()
                        fadeTo(c, m.volume / 100f, 1200)
                    } else applyPhaseMusic()
                }
            }
            M_PHASE -> {
                val m = Pomodoro.music(this, Pomodoro.phase)
                if (m.src == "none") {
                    doMusic(M_PAUSE)
                    return
                }
                val other = Pomodoro.music(this, if (Pomodoro.phase == Pomodoro.Phase.WORK) Pomodoro.Phase.SHORT else Pomodoro.Phase.WORK)
                withController { c ->
                    if (m.src == other.src && c.mediaItemCount > 0) {
                        // 作業と休憩で同じ曲の設定なら、今の曲を止めずに音量だけ変える
                        if (!c.isPlaying) {
                            c.volume = 0f
                            c.play()
                        }
                        fadeTo(c, m.volume / 100f, 2000)
                    } else {
                        applyPhaseMusic()
                    }
                }
            }
            M_RESUME -> {
                val m = Pomodoro.music(this, Pomodoro.phase)
                if (m.src == "none") return
                withController { c ->
                    if (c.mediaItemCount == 0) applyPhaseMusic()
                    else {
                        c.volume = 0f
                        c.play()
                        fadeTo(c, m.volume / 100f, 1200)
                    }
                }
            }
            M_PAUSE -> withController { c ->
                if (!c.isPlaying) return@withController
                val back = c.volume
                fadeTo(c, 0f, 1200) {
                    c.pause()
                    c.volume = back
                }
            }
            M_RESTORE -> withController { c ->
                if (c.isPlaying) fadeTo(c, 0f, 1200) {
                    c.pause()
                    c.volume = 1f
                } else c.volume = 1f
            }
        }
    }

    /** 今の時間（作業／休憩）に設定された曲を、設定された音量で流す */
    private fun applyPhaseMusic() {
        val m = Pomodoro.music(this, Pomodoro.phase)
        if (m.src == "none") {
            doMusic(M_PAUSE)
            return
        }
        val key = "timer:" + m.src
        val app = applicationContext
        Thread {
            val all = MusicLibrary.load(app)
            var name = "すべての曲"
            var listId = -1L
            val songs: List<Song> = if (m.src.startsWith("list:")) {
                val id = m.src.removePrefix("list:").toLongOrNull() ?: -1L
                val p = PlaylistStore.load(app).firstOrNull { it.id == id }
                if (p == null) all else {
                    PlaylistStore.relink(p, all.associateBy { it.id }, all.associateBy { it.key })
                    name = "プレイリスト · ${p.name}"
                    listId = p.id
                    val byId = all.associateBy { it.id }
                    p.items.mapNotNull { byId[it.songId] }
                }
            } else all
            main.post {
                if (songs.isEmpty()) {
                    doMusic(M_PAUSE)
                    return@post
                }
                withController { c ->
                    val vol = m.volume / 100f
                    if (Prefs.queueKey(this) == key && c.mediaItemCount > 0) {
                        // 同じ曲の並びなら、止めずに音量だけ変える
                        c.shuffleModeEnabled = m.shuffle
                        if (!c.isPlaying) {
                            c.volume = 0f
                            c.play()
                        }
                        fadeTo(c, vol, 2000)
                    } else {
                        fadeTo(c, 0f, if (c.isPlaying) 800L else 0L) {
                            val start = if (m.shuffle) songs.indices.random() else 0
                            c.setMediaItems(songs.map { it.toMediaItem() }, start, 0L)
                            c.shuffleModeEnabled = m.shuffle
                            c.volume = 0f
                            c.prepare()
                            c.play()
                            Prefs.setQueue(this, name, listId, key)
                            fadeTo(c, vol, 2000)
                        }
                    }
                }
            }
        }.start()
    }

    override fun onDestroy() {
        alive = false
        main.removeCallbacksAndMessages(null)
        releaseWake()
        controller?.release()
        controller = null
        super.onDestroy()
    }
}
