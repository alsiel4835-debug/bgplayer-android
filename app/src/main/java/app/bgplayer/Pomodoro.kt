package app.bgplayer

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * ポモドーロタイマーの状態と設定。
 * 時間は「終わる時刻」で持つので、画面を閉じても、アプリが裏にいてもずれない。
 * 実際に時間を見張って、作業／休憩の切り替えと曲の切り替えをするのは TimerService。
 */
object Pomodoro {
    enum class Phase(val label: String) { WORK("作業"), SHORT("休憩"), LONG("長い休憩") }

    /** 作業中・休憩中に流す曲の設定。src は "all"（すべての曲）／"list:<id>"（プレイリスト）／"none"（流さない） */
    class Music(val src: String, val shuffle: Boolean, val volume: Int)

    var phase = Phase.WORK
        private set
    var running = false
        private set
    /** 今のセットで終わった作業の回数（長い休憩が終わると0に戻る） */
    var cycle = 0
        private set
    private var endAt = 0L
    private var remainMs = -1L
    private var loaded = false

    private fun sp(c: Context) = Prefs.sp(c)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val s = sp(c)
        phase = Phase.values().getOrElse(s.getInt("pomoPhase", 0)) { Phase.WORK }
        cycle = s.getInt("pomoCycle", 0)
        remainMs = s.getLong("pomoRemain", -1L)
        running = s.getBoolean("pomoRunning", false)
        endAt = s.getLong("pomoEnd", 0L)
    }

    private fun save(c: Context) {
        sp(c).edit()
            .putInt("pomoPhase", phase.ordinal)
            .putInt("pomoCycle", cycle)
            .putLong("pomoRemain", remainMs)
            .putBoolean("pomoRunning", running)
            .putLong("pomoEnd", endAt)
            .apply()
    }

    // ───── 設定（分）

    fun minutes(c: Context, p: Phase): Int = when (p) {
        Phase.WORK -> sp(c).getInt("pomoWork", 25)
        Phase.SHORT -> sp(c).getInt("pomoShort", 5)
        Phase.LONG -> sp(c).getInt("pomoLong", 15)
    }

    fun setMinutes(c: Context, p: Phase, v: Int) {
        val k = when (p) { Phase.WORK -> "pomoWork"; Phase.SHORT -> "pomoShort"; Phase.LONG -> "pomoLong" }
        sp(c).edit().putInt(k, v).apply()
        // 止まっていて、まだ始めていないなら、表示もすぐ新しい長さにする
        if (p == phase && !running) {
            remainMs = -1L
            save(c)
        }
    }

    /** 長い休憩までの作業の回数 */
    fun cycles(c: Context): Int = sp(c).getInt("pomoCycles", 4)
    fun setCycles(c: Context, v: Int) = sp(c).edit().putInt("pomoCycles", v).apply()

    fun auto(c: Context): Boolean = sp(c).getBoolean("pomoAuto", true)
    fun setAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("pomoAuto", v).apply()

    fun alert(c: Context): Boolean = sp(c).getBoolean("pomoAlert", true)
    fun setAlert(c: Context, v: Boolean) = sp(c).edit().putBoolean("pomoAlert", v).apply()

    private fun mk(p: Phase) = if (p == Phase.WORK) "work" else "break"

    fun music(c: Context, p: Phase): Music {
        val k = mk(p)
        val s = sp(c)
        return Music(
            s.getString("pomoSrc_$k", "all") ?: "all",
            s.getBoolean("pomoShuf_$k", true),
            s.getInt("pomoVol_$k", 100)
        )
    }

    fun setMusic(c: Context, p: Phase, m: Music) {
        val k = mk(p)
        sp(c).edit()
            .putString("pomoSrc_$k", m.src)
            .putBoolean("pomoShuf_$k", m.shuffle)
            .putInt("pomoVol_$k", m.volume)
            .apply()
    }

    // ───── 時間

    fun total(c: Context, p: Phase = phase): Long = 60_000L * minutes(c, p)

    fun remaining(c: Context): Long =
        if (running) max(0L, endAt - System.currentTimeMillis())
        else if (remainMs < 0) total(c) else remainMs

    fun endAt(): Long = endAt

    /** まだ始めていない（残りが満タン） */
    fun fresh(c: Context): Boolean = !running && (remainMs < 0 || remainMs >= total(c))

    // ───── 操作（画面と TimerService から呼ぶ）

    fun start(c: Context) {
        load(c)
        if (running) return
        endAt = System.currentTimeMillis() + remaining(c)
        running = true
        save(c)
    }

    fun pause(c: Context) {
        load(c)
        if (!running) return
        remainMs = max(0L, endAt - System.currentTimeMillis())
        running = false
        save(c)
    }

    /** 今の時間をはじめに戻して止める */
    fun reset(c: Context) {
        load(c)
        running = false
        remainMs = -1L
        save(c)
    }

    fun setPhase(c: Context, p: Phase) {
        load(c)
        phase = p
        running = false
        remainMs = -1L
        save(c)
    }

    /**
     * 今の時間を終えて次へ進む。completed=true は時間どおり終わったとき（作業なら記録に残す）。
     * 次の時間を自動で始めるかどうかは、keepRunning で決める。
     */
    fun advance(c: Context, completed: Boolean, keepRunning: Boolean) {
        load(c)
        if (phase == Phase.WORK) {
            if (completed) record(c, minutes(c, Phase.WORK))
            cycle++
            phase = if (cycle >= cycles(c)) Phase.LONG else Phase.SHORT
        } else {
            if (phase == Phase.LONG) cycle = 0
            phase = Phase.WORK
        }
        remainMs = -1L
        running = keepRunning
        if (running) endAt = System.currentTimeMillis() + total(c)
        save(c)
    }

    // ───── 記録（日ごとの回数と分）

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun hist(c: Context): JSONObject = try {
        JSONObject(sp(c).getString("pomoHist", "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    private fun record(c: Context, mins: Int) {
        val h = hist(c)
        val key = dayFmt.format(Date())
        val a = h.optJSONObject(key) ?: JSONObject()
        a.put("n", a.optInt("n") + 1).put("m", a.optInt("m") + mins)
        h.put(key, a)
        // 古い記録は60日分だけ残す
        val cut = dayFmt.format(Date(System.currentTimeMillis() - 60L * 86_400_000L))
        val old = mutableListOf<String>()
        h.keys().forEach { if (it < cut) old += it }
        old.forEach { h.remove(it) }
        sp(c).edit().putString("pomoHist", h.toString()).apply()
    }

    /** 今日の（回数, 分） */
    fun today(c: Context): Pair<Int, Int> {
        val a = hist(c).optJSONObject(dayFmt.format(Date())) ?: return 0 to 0
        return a.optInt("n") to a.optInt("m")
    }

    /** 直近7日の（曜日, 回数）。最後が今日 */
    fun week(c: Context): List<Pair<String, Int>> {
        val h = hist(c)
        val names = arrayOf("日", "月", "火", "水", "木", "金", "土")
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)
        return (0 until 7).map {
            val key = dayFmt.format(cal.time)
            val label = names[cal.get(Calendar.DAY_OF_WEEK) - 1]
            val n = h.optJSONObject(key)?.optInt("n") ?: 0
            cal.add(Calendar.DAY_OF_YEAR, 1)
            label to n
        }
    }
}
