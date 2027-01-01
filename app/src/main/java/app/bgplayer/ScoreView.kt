package app.bgplayer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 楽譜：ジャケットのまわりに線を並べた、円い図形楽譜のビジュアライザー。
 * 線は1本ずつ受け持つ音の高さが決まっていて、鳴るとまっすぐ伸びて縮む。内側の輪が低い音、外側が高い音。
 * 線の並びは曲名から決まるので、同じ曲ならいつも同じ形になる。見た目のつまみは ScoreOpts。
 */
class ScoreView(context: Context) : FuseView(context) {
    /** ジャケットのふちの細い輪：true ならタイマーの残り、false なら曲の進み */
    var ringTimer = false
        set(v) { if (field != v) { field = v; invalidate() } }

    /** 白い紙の上に描くとき。線を暗い色にする */
    var light = false
        set(v) {
            if (field == v) return
            field = v
            pale = if (v) 0xFF8D8378.toInt() else 0xFFA8A298.toInt()
            bright = if (v) 0xFF2B2724.toInt() else 0xFFF3F0E8.toInt()
            palFor = null
            invalidate()
        }
    private var pale = 0xFFA8A298.toInt() // 色をつけない線
    private var bright = 0xFFF3F0E8.toInt() // いちばん目立つ線
    /** 描くたびに呼ぶ（後ろの絵をぼかして敷く操作盤が、追いかけて描き直すため） */
    var watcher: (() -> Unit)? = null

    override val spins = false
    private val motion = ValueAnimator.areAnimatorsEnabled()
    private val levels = SoundLevels()

    /** 1本の線。x＝いまの伸び（0〜1）、u＝その速さ、hit＝鳴った瞬間の色の残り、lead＝主役の色の残り */
    private class Line(val angle: Float, val band: Int, val z: Float, val rest: Float) {
        val height = (band - 2) / 84f
        var x = 0f
        var u = 0f
        var hit = 0f
        var lead = 0f
        var tied = 0f // 「鳴った線どうし」のつなぎに加わっている強さ（0〜1）
        // 描くたびに決まるもの
        var a = 0f
        var inner = 0f
        var outer = 0f
        var px = 0f
        var py = 0f
        var color = 0
        var bar = 0f
        var zz = 0f
        val now get() = x.coerceIn(0f, 1f)
    }

    private class Ring(val r: Float, val len: Float, val lines: List<Line>) {
        var mean = 0f
        var rNow = r
        /** 「数秒の跡」：円を TRAIL 個に分けた、それぞれの強さ */
        val trail = FloatArray(TRAIL)
        /** 円の大きくなり方：いまの強さ（0〜1）と、それで外へ動いた分 */
        var grow = 0f
        var turn = 0f // いまの回転
        val wrap = FloatArray(WRAP) // 「円にまとう」糸の、1周の場所ごとの強さ
        var out = 0f
        /** ほかの円の使い方：高さ6つに分けた強さ、ならした強さ、星の位置、傾きの向き、音名ごとの強さ */
        val form = FloatArray(SPLIT)
        var calm = 0f
        var orbit = r * 7f % 1f
        var axis = r * 23f % TAU
        val chroma = FloatArray(12)
        val swell = FloatArray(12) // 「音名の縦幅」の、音名ごとのふくらみ
    }

    private class Sheet(val title: String, val rings: List<Ring>, var soft: Float)

    private val sheets = object : LinkedHashMap<String, Sheet>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Sheet>?) = size > 4
    }
    private var playingTitle: String? = null
    private var softSaved = false
    private var linkAlpha = 1f // 波とまっすぐを替えるときの、つなぎの濃さ
    private var nextSoft = -1f

    // つまみ（変わったら reload）
    private var groups = 0; private var lineN = 0; private var shape = 0; private var link = 0
    private val filter = ScoreFilter()
    private var plate = false
    private var fixed = false // 円の色を、円ごとに固定するか
    private var bars = true // 縦棒を見せるか。見せなくても場所は動いていて、つなぎはその先どうしを結ぶ
    private var glass = 0; private var power = 0f // フィルターの種類と強さ
    private var shotAt = 0L
    private var sway = 0; private var swaySize = 0f // 円の大きくなり方
    private var tieVolume = true
    private var bond = 1f // つなぎのしっかりさ（0＝淡くほどける、1＝濃い）
    private var ringUse = 0 // 円の使い方
    private var look = 0; private var fade = 0 // 線の見た目と、外へ行くほど薄くするか
    private var tempo = false; private var haste = 1f // 曲の細かさに合わせた、動きの速さ（1＝選んだ動き方のまま）
    private var calm = 0f; private var gain = 1f // 静かな曲で動きを小さくする割合と、いまの倍率
    private var reach = 1f; private var move = 0; private var spread = 0
    private var turn = 0; private var lap = 60; private var role = 0; private var byArea = true; private var colorN = 3
    private var pal = IntArray(0)
    private var trio = IntArray(3)
    private var palFor: Bitmap? = null

    private var lastAt = 0L
    private var rot = 0f
    private var turnSpeed = 0f
    private val pitch = SoundPitch()
    private class Note(val midi: Int, val at: Float, var end: Float)
    private val song = ArrayDeque<Note>() // 「まるい五線譜」の音符
    private var clock = 0f
    private var middle = 72f // 五線の真ん中に置く高さ
    private var counted = false // この曲を「聴いた回数」に数えたか
    private var countFrom = 0f
    private var lastFrac = 0f
    /** 「プレイリストの輪」：流す順に並べた曲の長さと、いまの曲が何番目か */
    var queue = FloatArray(0)
        set(v) { field = v; invalidate() }
    val wantsQueue get() = ringUse == 12
    var queueAt = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    private var head = 0f // 「数秒の跡」の針の位置（0〜1）
    private val path = Path()
    private val m = Matrix()
    private val rect = RectF()
    private var shader: BitmapShader? = null
    private var shaderFor: Bitmap? = null
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)

    init { reload() }

    /** つまみを変えたあとに呼ぶ */
    fun reload() {
        val c = context
        groups = ScoreOpts.GROUPS.get(c); lineN = ScoreOpts.LINES.get(c)
        shape = ScoreOpts.SHAPE.get(c); link = ScoreOpts.LINK.get(c); tieVolume = ScoreOpts.TIE.get(c) == 1
        reach = ScoreOpts.REACH.get(c) / 100f; move = ScoreOpts.MOVE.get(c); spread = ScoreOpts.SPREAD.get(c)
        look = ScoreOpts.INK.get(c); fade = ScoreOpts.FADE.get(c)
        fixed = ScoreOpts.HUE.get(c) == 1
        bars = ScoreOpts.BAR.get(c) == 0
        plate = ScoreOpts.PLATE.get(c) == 1
        glass = ScoreOpts.FILTER.get(c); power = ScoreOpts.POWER.get(c) / 100f; shotAt = 0L
        sway = ScoreOpts.SWAY.get(c); swaySize = ScoreOpts.SWAY_SIZE.get(c) / 100f
        ringUse = ScoreOpts.RING.get(c)
        calm = ScoreOpts.CALM.get(c) / 100f
        tempo = ScoreOpts.TEMPO.get(c) == 1; levels.fine = ScoreOpts.SENSE.get(c) == 1
        turn = ScoreOpts.TURN.get(c); lap = ScoreOpts.LAP.get(c)
        role = ScoreOpts.ROLE.get(c); byArea = ScoreOpts.PICK.get(c) == 0; colorN = ScoreOpts.COLORS.get(c)
        palFor = null
        invalidate()
    }

    private fun colors() {
        val b = picture()
        if (palFor === b && pal.isNotEmpty()) return
        palFor = b
        val src = b ?: Art.scene(sceneIndex(title), 128)
        pal = ScoreColors.palette(src, colorN, byArea, light)
        trio = ScoreColors.trio(src, byArea, light)
    }

    /** 曲名から決まる線の並び */
    private fun sheet(): Sheet = sheets.getOrPut("$groups/$lineN/$title") {
        val rings = (0 until groups).map { j ->
            val rnd = java.util.Random(title.hashCode() * 31L + j)
            val b0 = 2f + 86f * j / groups
            val b1 = min(89f, 2f + 86f * (j + 1) / groups + 2f)
            val r = if (groups < 2) .5f else .47f + min(.08f, .2f / (groups - 1)) * j
            val gaps = FloatArray(lineN) { .45f + rnd.nextFloat() * 1.1f }
            val sum = gaps.sum()
            var a = rnd.nextFloat() * TAU
            val shift = rnd.nextFloat()
            Ring(r, .4f - (r - .47f) * .56f, gaps.mapIndexed { i, g ->
                a += g / sum * TAU
                // 低い→高い→低い と1周するので、輪につなぎ目ができない
                val u = ((i + .5f) / lineN + shift) % 1f
                val k = if (u < .5f) u * 2 else 2 - u * 2
                Line(a, (b0 + max(0f, b1 - b0 - 3) * k).toInt().coerceIn(0, SoundLevels.BANDS - 3), rnd.nextFloat(), .045f + .075f * rnd.nextFloat())
            })
        }
        val known = ScoreOpts.soft(context, title)
        Sheet(title, rings, if (known >= 0f) known else .2f)
    }

    // ───────────────────────── 動き

    private fun tick(s: Sheet) {
        val at = SystemClock.uptimeMillis()
        val dt = if (lastAt == 0L) .016f else min(100L, at - lastAt) / 1000f
        lastAt = at
        if (dt <= 0f) return
        if (playingTitle != s.title) {
            playingTitle?.let { ScoreMap.of(context, it).save() }
            playingTitle = s.title
            counted = false; countFrom = 0f; song.clear()
            softSaved = false
            nextSoft = -1f
            linkAlpha = 1f
            levels.newSong()
            pitch.newSong()
        }
        val run = playing && active
        var heard = false
        if (run) {
            SoundTap.want()
            heard = levels.update()
            learn(s)
            if (heard) ScoreMap.of(context, s.title).add(songFrac) { levels.part(it) }
        } else ScoreMap.of(context, s.title).save()
        if (nextSoft >= 0f) {
            linkAlpha -= dt * 2f
            if (linkAlpha <= 0f) { linkAlpha = 0f; s.soft = nextSoft; nextSoft = -1f }
        } else if (linkAlpha < 1f) linkAlpha = min(1f, linkAlpha + dt * 2f)

        val spin = if (run && motion && turn != 0) 1f else 0f
        turnSpeed += (spin - turnSpeed) * min(1f, dt * 2.5f)
        if (abs(turnSpeed - spin) < .01f) turnSpeed = spin
        rot = (rot + TAU / lap * dt * turnSpeed * if (turn == 3 && heard) levels.push else 1f) % TAU

        val quiet = calm * (1f - levels.energy)
        if (heard) gain += (1f - .85f * quiet - gain) * min(1f, dt * 2f)
        // 静かな曲は、細かい音でもあまり急がせない
        val want = if (tempo) 1f + 3f * ((levels.pace - 2f) / 4f).coerceIn(0f, 1f) * (1f - quiet) else 1f
        haste += (want - haste) * min(1f, dt * 1.5f)
        // 速くしすぎない（いちばん速くても「きびきび」と同じくらい）
        val quick = min(haste, max(1f, sqrt(PULL[0] / PULL[move])))

        // 「数秒の跡」の針を進め、通った所をいったん消す
        val from = (head * TRAIL).toInt()
        if (run) head = (head + dt / TRAIL_SEC) % 1f
        val to = (head * TRAIL).toInt()
        if (to != from) for (r in s.rings) { var i = from; while (i != to) { i = (i + 1) % TRAIL; r.trail[i] = 0f } }

        val amount = (if (motion) 1f else .4f) * gain
        var busy = turnSpeed > 0f || linkAlpha < 1f || nextSoft >= 0f
        var lead: Line? = null
        for (r in s.rings) {
            val raw = FloatArray(r.lines.size) { if (heard) levels.level(r.lines[it].band) * amount else 0f }
            val y = if (heard) spreadOut(r, raw, amount) else raw
            var sum = 0f
            r.lines.forEachIndexed { i, q ->
                if (raw[i] - q.x > .16f) q.hit = min(1f, q.hit + dt * 14f)
                q.hit *= exp(-dt * 2.6f)
                val h = dt / 8
                for (k in 0 until 8) {
                    val up = y[i] > q.x
                    val pull = if (move == 3 && !up) 120f else PULL[move]
                    q.u += ((y[i] - q.x) * pull * quick * quick - q.u * (if (up) DRAG_UP else DRAG_DOWN)[move] * quick) * h
                    q.x += q.u * h
                }
                if (abs(q.x) > .003f || abs(q.u) > .01f) busy = true
                else if (!run) { q.x = 0f; q.u = 0f }
                if (q.hit > .02f) busy = true
                sum += q.now
                if (q.x > .18f && q.x > (lead?.x ?: 0f)) lead = q
            }
            r.mean = sum / r.lines.size
            if (run) r.trail[to] = max(r.trail[to], min(1f, raw.average().toFloat() * 2.2f))
        }
        if ((link == 6 || link == 8) && bindLines(s, heard, dt)) busy = true
        if (ringUse >= 5) stepRings(s, run, heard, amount, dt)
        if (sway != 0 && growRings(s, heard, amount, dt)) busy = true
        for (r in s.rings) for (q in r.lines) {
            val on = q === lead
            q.lead += ((if (on) 1f else 0f) - q.lead) * min(1f, dt * if (on) 16f else 3f)
        }
        if (run || (busy && active)) postInvalidateOnAnimation() else lastAt = 0L
    }

    /** 「鳴った線どうし」で結ぶ線を選ぶ（強い順に、大きい音で8本、小さい音で5本まで）。静かなときは、短い線も拾い、ゆっくり離す */
    private fun bindLines(s: Sheet, heard: Boolean, dt: Float): Boolean {
        bond = if (!tieVolume) 1f else if (heard) levels.volume else bond
        val cut = .22f * (.35f + .65f * bond)
        val all = s.rings.flatMap { it.lines }
        // 「円にまとう」は円ごとに4本まで、「鳴った線どうし」は全体で選ぶ
        val on = if (link == 8) s.rings.flatMap { r -> r.lines.filter { it.x > cut }.sortedByDescending { it.x }.take(4) }
            else all.filter { it.x > cut }.sortedByDescending { it.x }.take(5 + (3.4f * bond).toInt())
        var busy = false
        for (q in all) {
            val want = if (q in on) min(1f, (q.now - cut) / (cut * 1.1f)) else 0f
            q.tied += (want - q.tied) * min(1f, dt * if (want > q.tied) 9f else 2.4f + 5f * bond)
            if (q.tied < .01f) q.tied = 0f else busy = true
        }
        return busy
    }

    /** 輪 j の受け持つ高さを6つに分けた、それぞれの強さを want に入れる。合計を返す */
    private fun split(j: Int, n: Int, heard: Boolean, amount: Float): Float {
        val k = SPLIT
        val b0 = 2f + 86f * j / n
        val step = 86f / n / k
        var sum = 0f
        for (i in 0 until k) {
            var v = 0f
            if (heard) {
                var b = b0 + step * i
                while (b < b0 + step * (i + 1)) { v = max(v, levels.level(b.toInt()) * amount); b += 3f }
            }
            want[i] = v
            sum += v
        }
        return sum
    }

    /** 音名・五線譜・惑星など、円の使い方ごとの動きを進める */
    private fun stepRings(s: Sheet, run: Boolean, heard: Boolean, amount: Float, dt: Float) {
        val n = s.rings.size
        if (run && motion) clock += dt
        if (ringUse == 5 || ringUse == 6 || ringUse == 13) {
            if (!heard) pitch.fade(dt)
            else if (pitch.update(dt) && ringUse == 6) {
                val now = pitch.melody
                val old = song.lastOrNull()
                if (now >= 0) {
                    middle += (now - middle) * .03f
                    if (old != null && old.midi == now && clock - old.end < .2f) old.end = clock else song.addLast(Note(now, clock, clock))
                }
                while (song.isNotEmpty() && clock - song.first().end > STAFF_SEC) song.removeFirst()
            }
        }
        s.rings.forEachIndexed { j, r ->
            val v = min(1f, split(j, n, heard, amount) / SPLIT * 1.8f)
            r.calm += (v - r.calm) * min(1f, dt * if (v > r.calm) 5f else 1.8f)
            for (i in want.indices) r.form[i] += (want[i] - r.form[i]) * min(1f, dt * if (want[i] > r.form[i]) 14f else 4f)
            if (run && motion) {
                r.orbit = (r.orbit + dt * (.015f + .32f * r.calm * r.calm) * if (j % 2 == 0) 1 else -1) % 1f
                r.axis = (r.axis + dt * (.12f + .05f * j) * if (j % 2 == 0) 1 else -1) % TAU
            }
            if (ringUse == 5 || ringUse == 13) {
                r.chroma.fill(0f)
                for (k in SoundPitch.NOTES * j / n until SoundPitch.NOTES * (j + 1) / n) {
                    val c = (SoundPitch.LOW + k) % 12
                    r.chroma[c] = max(r.chroma[c], pitch.notes[k])
                }
                // 大きい音ほど大きくふくらむ。ふくらむのは速く、しぼむのはゆっくり
                val big = (.45f + .55f * levels.volume) * min(1f, amount + .35f)
                for (k in 0 until 12) {
                    val to = if (heard) ((r.chroma[k] - .15f) / .6f).coerceIn(0f, 1f) * big else 0f
                    r.swell[k] += (to - r.swell[k]) * min(1f, dt * if (to > r.swell[k]) 13f else 3.5f)
                }
            }
        }
    }

    /** 円の大きくなり方を進める。円は丸いまま、音に合わせて中心から外へ広がり、ゆっくり戻る */
    private fun growRings(s: Sheet, heard: Boolean, amount: Float, dt: Float): Boolean {
        val n = s.rings.size
        val v = FloatArray(n) { min(1f, split(it, n, heard, amount) / SPLIT * 1.7f) }
        val all = v.sum()
        var busy = false
        s.rings.forEachIndexed { j, r ->
            val to = when (sway) {
                1 -> all / n // どの円も、全体の強さでそろって
                2 -> if (all < .02f) 0f else (v[j] / all * max(1f, n * .6f)).coerceAtMost(1f) * min(1f, all * 3f) // いちばん鳴っている高さの円が
                else -> v[j]
            }
            r.grow += (to - r.grow) * min(1f, dt * if (to > r.grow) 14f else 3.2f)
            if (r.grow > .005f) busy = true
        }
        return busy
    }

    /** 鳴った線から、まわりの線への伝わり方 */
    private fun spreadOut(r: Ring, raw: FloatArray, amount: Float): FloatArray {
        val n = raw.size
        return when (spread) {
            1 -> FloatArray(n) {
                max(raw[it], max(.62f * max(raw[(it + 1) % n], raw[(it + n - 1) % n]), .3f * max(raw[(it + 2) % n], raw[(it + n - 2) % n])))
            }
            2 -> {
                val far = max(1, min(n / 2, (n * .36f).roundToInt()))
                val gap = .62f / far
                val out = raw.copyOf()
                for (b in 1..far) {
                    val fade = (1f - b / (far + 1f)).pow(.8f) * amount
                    for (i in 0 until n) {
                        val v = levels.level(r.lines[i].band, b * gap) * fade
                        val p = (i + b) % n
                        val q = (i + n - b) % n
                        if (v > out[p]) out[p] = v
                        if (v > out[q]) out[q] = v
                    }
                }
                out
            }
            3 -> {
                val o = raw.sortedArrayDescending()
                val k = max(1, (n * .3f).roundToInt())
                var s = 0f
                for (i in 0 until k) s += o[i] / k
                FloatArray(n) { s * (.72f + .28f * r.lines[it].z) + .12f * raw[it] }
            }
            else -> raw
        }
    }

    /** 曲の性格（波にするか、まっすぐか）を聴きながら決め、曲ごとに覚える */
    private fun learn(s: Sheet) {
        // 聴いた回数：30秒聴いたら1回。同じ曲をくり返したら、もう一度数える
        if (songFrac < .1f && lastFrac > .9f) { counted = false; countFrom = levels.heardSec }
        lastFrac = songFrac
        if (!counted && levels.heardSec - countFrom > 30f) { counted = true; ScoreOpts.addPlay(context, s.title) }
        if (levels.heardSec < 6f || nextSoft >= 0f) return
        val v = levels.soft
        val known = ScoreOpts.soft(context, s.title) >= 0f
        // 一度覚えた曲は、流れている間に形を変えない
        if (!known && abs(v - s.soft) > .12f && (levels.heardSec % 8f) < .1f) nextSoft = v
        if (!softSaved && levels.heardSec > 30f) {
            softSaved = true
            ScoreOpts.setSoft(context, s.title, v)
        }
    }

    // ───────────────────────── 描く

    private fun step(c: IntArray, x: Float): Int {
        if (c.size < 2) return c[0]
        val v = x.coerceIn(0f, 1f) * (c.size - 1)
        val i = min(c.size - 2, v.toInt())
        return ScoreColors.mix(c[i], c[i + 1], (v - i - .38f) / .24f)
    }

    private fun part(k: Int) = pal[k % pal.size]

    private fun colorOf(q: Line, j: Int): Int = when (role) {
        0 -> part(j)
        1 -> step(pal, q.height)
        2 -> step(pal, q.x * 1.15f)
        3 -> ScoreColors.mix(ScoreColors.mix(trio[2], trio[1], q.x * 1.7f), trio[0], q.hit * 1.5f)
        4 -> part(0)
        5 -> ScoreColors.mix(ScoreColors.GREY, trio[0], q.lead)
        else -> if ((((q.a + TAU / 4) % TAU + TAU) % TAU) / TAU <= songFrac) trio[0] else trio[2]
    }

    private var cx = 0f
    private var cy = 0f
    private var s2 = 0f // 絵の半径
    private var w1 = 0f // 線の太さ

    private fun ink(p: Paint, color: Int, alpha: Float) {
        p.color = color
        p.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
    }

    override fun onDraw(c: Canvas) {
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        cx = width / 2f; cy = height / 2f
        s2 = side / 2f * .99f
        w1 = max(1.1f, s2 * .0075f)
        colors()
        val s = sheet()
        // となりの曲の写しを取るとき（ソフトウェア描画）は、動きを進めない
        if (c.isHardwareAccelerated) tick(s)
        place(s)
        if (glass == ScoreFilter.NONE) lines(c, s) else {
            // 加工は軽くないので、1秒に30回くらいまでにする
            val at = SystemClock.uptimeMillis()
            if (!c.isHardwareAccelerated || at - shotAt >= 28) {
                val f = filter.begin(glass, width, height, side)
                if (glass == ScoreFilter.FAR) {
                    // 外側の輪から順に描いて、そのたびに奥へ下げる
                    between(f, s)
                    for (j in s.rings.indices.reversed()) { ring(f, s, j); filter.back(power) }
                } else lines(f, s)
                filter.finish(glass, power)
                shotAt = if (c.isHardwareAccelerated) at else 0L
            } else postInvalidateOnAnimation()
            filter.show(c, glass, power, cx, cy, side, s2, plate)
        }
        jacket(c)
        watcher?.invoke()
    }

    /** ぼかして敷くための、ざっくりした絵（動きは進めない）。細かい粒は描かないので軽い */
    fun smear(c: Canvas) {
        if (s2 <= 0f || pal.isEmpty()) return
        val s = sheet()
        s.rings.forEachIndexed { j, r ->
            ink(stroke, if (fixed) part(j) else ScoreColors.mix(pale, ringColor(s, j, r.grow), .3f + .7f * r.grow), .55f)
            stroke.strokeWidth = s2 * .05f
            c.drawCircle(cx, cy, r.rNow * s2, stroke)
            stroke.strokeWidth = s2 * .03f
            for (q in r.lines) {
                ink(stroke, q.color, .3f + .5f * q.now)
                if (bars) c.drawLine(cx + cos(q.a) * q.inner * s2, cy + sin(q.a) * q.inner * s2, q.px, q.py, stroke)
            }
        }
        if (bmpPaint.shader != null) c.drawCircle(cx, cy, s2 * .4f, bmpPaint)
    }

    private fun lines(c: Canvas, s: Sheet) {
        between(c, s)
        for (j in s.rings.indices) ring(c, s, j)
    }

    /** 輪をまたぐつなぎ */
    private fun between(c: Canvas, s: Sheet) {
        if (link == 6) chords(c, s)
        if (link == 7) across(c, s)
    }

    /** ひとつの輪。「円にまとう」糸は、裏に回った所を先に、手前の所をあとに描く */
    private fun ring(c: Canvas, s: Sheet, j: Int) {
        if (link != 8) { hoops(c, s, j); return }
        measure(s.rings[j])
        weave(c, s.rings[j], j, false)
        hoops(c, s, j)
        weave(c, s.rings[j], j, true)
    }

    /**
     * 糸の強さを、円の1周の場所ごとに決める。鳴っている音どうしを、円の近いほうの道のりで結ぶ。
     * 糸の通り道はいつも同じで、濃さだけが変わるので、結ぶ相手が変わっても急に動かない。
     */
    private fun measure(r: Ring) {
        r.wrap.fill(0f)
        val on = r.lines.filter { it.tied > .02f }
        for (i in on.indices) for (k in 0 until i) {
            val a = (on[i].angle / TAU % 1f + 1f) % 1f
            val b = (on[k].angle / TAU % 1f + 1f) % 1f
            var from = a
            var len = (b - a + 1f) % 1f
            if (len > .5f) { from = b; len = 1f - len }
            val v = min(on[i].tied, on[k].tied) * (1f - .5f * len)
            val n = (len * WRAP).toInt()
            val i0 = (from * WRAP).toInt()
            for (x in 0..n) {
                val edge = min(1f, min(x, n - x) / 9f) // 両端は細くしぼる
                val q = (i0 + x) % WRAP
                r.wrap[q] = max(r.wrap[q], v * (.25f + .75f * edge))
            }
        }
    }

    /** 円に巻きつく糸。front：手前を通る所だけ／裏を通る所だけ を描く */
    private fun weave(c: Canvas, r: Ring, j: Int, front: Boolean) {
        var red = 0f; var green = 0f; var blue = 0f; var all = 0f
        for (q in r.lines) if (q.tied > .02f) {
            val col = if (role == 4) part(1) else q.color
            red += Color.red(col) * q.tied; green += Color.green(col) * q.tied; blue += Color.blue(col) * q.tied; all += q.tied
        }
        if (all <= 0f) return
        val col = Color.rgb((red / all).toInt(), (green / all).toInt(), (blue / all).toInt())
        val mid = r.rNow - .011f
        val strong = min(1f, .35f + .85f * bond) * if (front) 1f else .4f
        for (h in 0 until 3) { // 糸は3本。巻く回数と大きさを少しずつ変えて、そろいすぎないようにする
            val turns = 9 + 2 * j + h * 2
            val shift = h * TAU / 3 + j
            val high = wrapHigh * (1f - .17f * h)
            for (i in 0 until WRAP) {
                val v = r.wrap[i]
                if (v < .04f) continue
                val p0 = TAU * turns * i / WRAP + shift
                if ((cos(p0 + TAU * turns * .5f / WRAP) > 0f) != front) continue
                val p1 = TAU * turns * (i + 1) / WRAP + shift
                val a0 = TAU * i / WRAP + r.turn
                val a1 = TAU * (i + 1) / WRAP + r.turn
                val r0 = (mid + high * (.3f + .7f * v) * sin(p0)) * s2
                val r1 = (mid + high * (.3f + .7f * r.wrap[(i + 1) % WRAP]) * sin(p1)) * s2
                val x0 = cx + cos(a0) * r0; val y0 = cy + sin(a0) * r0
                val x1 = cx + cos(a1) * r1; val y1 = cy + sin(a1) * r1
                val k = min(LEVELS - 1, (v * LEVELS).toInt())
                val g = ticks[k]
                if (look == 5) {
                    val w = s2 * (.016f - .009f * bond)
                    for (q in 0 until 1 + (v * (1f + 3f * bond)).roundToInt()) {
                        if (tickN[k] + 2 > g.size) break
                        val o = (i * 7 + q * 3 + j * 211 + h * 97) and 1023
                        val t = noise[o]
                        g[tickN[k]++] = x0 + (x1 - x0) * t + (noise[(o + 1) and 1023] - .5f) * w
                        g[tickN[k]++] = y0 + (y1 - y0) * t + (noise[(o + 2) and 1023] - .5f) * w
                    }
                } else if (tickN[k] + 4 <= g.size) {
                    g[tickN[k]++] = x0; g[tickN[k]++] = y0; g[tickN[k]++] = x1; g[tickN[k]++] = y1
                }
            }
        }
        for (k in 0 until LEVELS) flush(c, k, col, min(1f, (k + .7f) / LEVELS * 1.15f) * strong * FADE_LINK[fade])
    }

    /** 輪そのものと、その線・つなぎ */
    private fun hoops(c: Canvas, s: Sheet, j: Int) {
        val r = s.rings[j]
        links(c, s, r, j)
        if (bars) for (q in r.lines) spoke(c, q, r.rNow)
        val a0 = if (role == 0 || role == 4) 1f else .55f
        // 線をやわらかくしたときは、輪も控えめにする
        val a = a0 * (if (look == 0) 1f else .6f) * FADE_RING[fade]
        if (ringUse >= 5) { moreRing(c, s, r, j); return }
        if (ringUse != 0) { useRing(c, s, r, j); return }
        if (sway != 0) {
            // 大きくなった円は、色をつけて目立たせる
            val v = r.grow
            ink(stroke, if (fixed) part(j) else ScoreColors.mix(pale, ringColor(s, j, v), .3f + .7f * v), if (fixed) .7f + .3f * v else .5f + .4f * v)
            stroke.strokeWidth = w1 * (1f + .5f * v)
            hoop(c, r.rNow)
            hoop(c, r.rNow - .022f)
            return
        }
        ink(stroke, if (fixed) part(j) else when (role) { 0 -> part(j); 4 -> part(3); 1 -> step(pal, (j + .5f) / s.rings.size); else -> pale }, a)
        stroke.strokeWidth = w1
        hoop(c, r.rNow)
        hoop(c, r.rNow - .022f)
    }

    /** 画面が隠れたら、「曲の地図」をファイルに残す */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) playingTitle?.let { ScoreMap.of(context, it).save() }
    }

    // ───────────────────────── 円の使い方

    private val ticks = Array(LEVELS) { FloatArray(ScoreMap.BINS * 13 * 2) }
    private val tickN = IntArray(LEVELS)
    private val whole = FloatArray(ScoreMap.BINS)
    private val want = FloatArray(SPLIT)
    private var wrapHigh = .05f // 糸が円から離れる幅（となりの円の糸とからまりすぎない大きさ）

    /** 円の色。v は強さ（0〜1）：色の役割が輪ごとに決まっていないときは、強いほど目立つ色にする */
    private fun ringColor(s: Sheet, j: Int, v: Float): Int = if (fixed) part(j) else when (role) {
        0 -> part(j)
        4 -> part(3)
        1 -> step(pal, (j + .5f) / s.rings.size)
        2 -> step(pal, v)
        else -> ScoreColors.mix(ScoreColors.mix(trio[2], trio[1], v * 2f), trio[0], v * 2f - 1f)
    }

    /**
     * 円の at（0〜1、12時から右回り）の所に、強さ v の刻みを1つ足す。group は、まとめて描く色・濃さの組。
     * 砂粒のときは、刻みの代わりに粒を散らす（v が強いほど多く、広く）
     */
    private fun tick(group: Int, at: Float, radius: Float, v: Float, high: Float, seed: Int) {
        val g = ticks[group]
        if (look == 5) {
            val n = 2 + (v * 11f).toInt()
            for (i in 0 until n) {
                if (tickN[group] + 2 > g.size) return
                val a = (at + (noise[(seed * 7 + i * 2) and 1023] - .5f) / ScoreMap.BINS * 1.6f) * TAU - TAU / 4
                val p = (radius + (noise[(seed * 7 + i * 2 + 1) and 1023] - .5f) * high * (.15f + v) * 1.3f) * s2
                g[tickN[group]++] = cx + cos(a) * p
                g[tickN[group]++] = cy + sin(a) * p
            }
            return
        }
        if (tickN[group] + 4 > g.size) return
        val a = at * TAU - TAU / 4
        val x = cos(a); val y = sin(a)
        val h = high * (.06f + .94f * v) / 2
        g[tickN[group]++] = cx + x * (radius - h) * s2
        g[tickN[group]++] = cy + y * (radius - h) * s2
        g[tickN[group]++] = cx + x * (radius + h) * s2
        g[tickN[group]++] = cy + y * (radius + h) * s2
    }

    private fun flush(c: Canvas, group: Int, color: Int, alpha: Float) {
        val n = tickN[group]
        tickN[group] = 0
        if (n == 0) return
        ink(stroke, color, 1f)
        if (look == 5) {
            stroke.alpha = (alpha * 255).toInt()
            stroke.strokeWidth = max(1.5f, w1 * .85f)
            c.drawPoints(ticks[group], 0, n, stroke)
        } else strokes(alpha, w1 * .8f) { c.drawLines(ticks[group], 0, n, stroke) }
    }

    private fun base(c: Canvas, radius: Float, alpha: Float) {
        ink(stroke, pale, alpha)
        stroke.strokeWidth = max(1f, w1 * .6f)
        hoop(c, radius)
    }

    private fun useRing(c: Canvas, s: Sheet, r: Ring, j: Int) {
        // となりの輪とぶつからない太さ
        val high = if (s.rings.size < 2) .07f else min(.07f, (s.rings[1].r - s.rings[0].r) * .8f)
        val radius = r.rNow - .011f
        when (ringUse) {
            1 -> { // 曲の地図：前半の組＝もう過ぎた所、後半の組＝前に聴いたときの記録（この先）
                base(c, radius, .18f)
                ScoreMap.of(context, s.title).read(j, s.rings.size, whole)
                val half = LEVELS / 2
                val now = songFrac * ScoreMap.BINS
                for (i in whole.indices) {
                    val v = whole[i]
                    if (v < 0) continue
                    tick(min(half - 1, (v * half).toInt()) + if (i <= now) 0 else half, (i + .5f) / ScoreMap.BINS, radius, v.pow(1.5f), high, i + j * 300)
                }
                for (k in 0 until half) {
                    val col = ringColor(s, j, (k + .5f) / half)
                    flush(c, k + half, col, .22f)
                    flush(c, k, col, .85f)
                }
                val a = songFrac * TAU - TAU / 4
                ink(fillP, bright, .9f)
                val p = (radius) * s2
                c.drawCircle(cx + cos(a) * p, cy + sin(a) * p, w1 * 1.3f, fillP)
            }
            2 -> { // 音量の弧
                base(c, radius, .18f)
                val v = min(1f, r.mean * 2.2f)
                val col = ringColor(s, j, v)
                if (look == 5) {
                    for (i in 0 until ScoreMap.BINS) {
                        val at = (i + .5f) / ScoreMap.BINS
                        if (at > v) break
                        tick(0, at, radius, .45f, high * .5f, i + j * 300)
                    }
                    flush(c, 0, col, .85f)
                } else {
                    ink(stroke, col, 1f)
                    strokes(.9f, w1 * 2.6f) { hoop(c, radius, upTo = v) }
                }
            }
            3 -> { // 数秒の跡
                base(c, radius, .18f)
                for (i in 0 until TRAIL) {
                    val v = r.trail[i]
                    if (v < .04f) continue
                    val age = ((head - i / TRAIL.toFloat()) % 1f + 1f) % 1f
                    tick(min(LEVELS - 1, (age * LEVELS).toInt()), (i + .5f) / TRAIL, radius, v, high, i + j * 300)
                }
                for (k in 0 until LEVELS) {
                    val young = 1f - (k + .5f) / LEVELS
                    flush(c, k, ringColor(s, j, young), .9f * young)
                }
            }
            else -> { // 1本だけ
                val v = min(1f, r.mean * 2.5f)
                ink(stroke, ringColor(s, j, v), 1f)
                strokes(.15f + .8f * v, w1 * (1f + 2f * v)) { hoop(c, radius) }
            }
        }
    }

    /** 円を1本、いまの stroke で描く。upTo は1周のどこまで描くか */
    private fun hoop(c: Canvas, radius: Float, upTo: Float = 1f) {
        if (upTo >= 1f) { c.drawCircle(cx, cy, s2 * radius, stroke); return }
        rect.set(cx - s2 * radius, cy - s2 * radius, cx + s2 * radius, cy + s2 * radius)
        c.drawArc(rect, -90f, 360f * upTo, false, stroke)
    }

    // 曲線の点（画面の座標）。curve で、選んだ線の見た目にして描く
    private val lineX = FloatArray(ScoreMap.BINS + 1)
    private val lineY = FloatArray(ScoreMap.BINS + 1)

    private fun curve(c: Canvas, n: Int, closed: Boolean, color: Int, alpha: Float, w: Float, seed: Int, fill: Float = 0f) {
        if (n < 2) return
        path.rewind()
        path.fillType = Path.FillType.WINDING
        for (i in 0 until n) if (i == 0) path.moveTo(lineX[0], lineY[0]) else path.lineTo(lineX[i], lineY[i])
        if (closed) path.close()
        if (fill > 0f) { ink(fillP, color, fill); c.drawPath(path, fillP) }
        if (look != 5) {
            ink(stroke, color, 1f)
            strokes(alpha, w) { c.drawPath(path, stroke) }
            return
        }
        val g = ticks[0]
        var k = 0
        val last = if (closed) n else n - 1
        for (i in 0 until last) {
            val e = (i + 1) % n
            val len = hypot(lineX[e] - lineX[i], lineY[e] - lineY[i])
            val m = max(1, (len / w1 * (.5f + 1.1f * w / w1)).roundToInt())
            for (q in 0 until m) {
                if (k + 2 > g.size) break
                val o = (seed * 31 + i * 9 + q * 3) and 1023
                val t = noise[o]
                g[k++] = lineX[i] + (lineX[e] - lineX[i]) * t + (noise[(o + 1) and 1023] - .5f) * w * 2.2f
                g[k++] = lineY[i] + (lineY[e] - lineY[i]) * t + (noise[(o + 2) and 1023] - .5f) * w * 2.2f
            }
        }
        tickN[0] = k
        flush(c, 0, color, alpha)
    }

    /** 円の from〜to（12時から右回りに 0〜1）を描く */
    private fun part(c: Canvas, radius: Float, from: Float, to: Float, color: Int, alpha: Float, w: Float, seed: Int) {
        val n = max(2, min(lineX.size, ((to - from) * ScoreMap.BINS).toInt() + 2))
        for (i in 0 until n) {
            val at = from + (to - from) * i / (n - 1)
            val a = at * TAU - TAU / 4
            val p = (radius) * s2
            lineX[i] = cx + cos(a) * p; lineY[i] = cy + sin(a) * p
        }
        curve(c, n, false, color, alpha, w, seed)
    }

    private fun moreRing(c: Canvas, s: Sheet, r: Ring, j: Int) {
        val n = s.rings.size
        val radius = r.rNow - .011f
        when (ringUse) {
            5 -> { // 音名の輪
                for (k in 0 until 12) {
                    val v = r.chroma[k]
                    val on = ((v - .2f) / .25f).coerceIn(0f, 1f)
                    part(c, radius, (k + .12f) / 12, (k + .88f) / 12, ScoreColors.mix(pale, ringColor(s, j, .35f + .65f * v), on), .22f + .73f * on, w1 * (.8f + 4.2f * on * if (n > 3) .7f else 1f), j * 12 + k)
                }
            }
            6 -> if (j == 0) staff(c, r)
            7 -> { // 惑星の軌道
                base(c, radius, .3f)
                val v = r.calm
                val col = ringColor(s, j, .3f + .7f * v)
                val way = if (j % 2 == 0) -1f else 1f
                val tail = .03f + .3f * v
                for (i in 0 until 8) part(c, radius, r.orbit + way * tail * (i + 1) / 8, r.orbit + way * tail * i / 8, col, .6f * (1f - i / 8f), w1 * (1f + 3f * v) * (1f - i / 9f), i)
                val a = r.orbit * TAU - TAU / 4
                val p = (radius) * s2
                ink(fillP, col, 1f)
                c.drawCircle(cx + cos(a) * p, cy + sin(a) * p, s2 * (.012f + .024f * v), fillP)
            }
            8 -> { // 形が変わる円：高さごとの強さを6方向（左右対称）に割り当てて、なめらかに結ぶ
                val m = ScoreMap.BINS
                val high = if (n > 3) .07f else .1f
                for (i in 0 until m) {
                    val at = i / m.toFloat()
                    val u = (if (at < .5f) at * 2 else 2 - at * 2) * (SPLIT - 1)
                    val k = min(SPLIT - 2, u.toInt())
                    val z = (u - k).let { it * it * (3 - 2 * it) }
                    val v = r.form[k] * (1 - z) + r.form[k + 1] * z
                    val a = at * TAU - TAU / 4
                    val p = (radius + high * (v - .1f) * (.75f + .25f * cos(u * TAU))) * s2
                    lineX[i] = cx + cos(a) * p; lineY[i] = cy + sin(a) * p
                }
                curve(c, m, true, ringColor(s, j, .25f + .75f * r.calm), .55f + .4f * r.calm, w1 * (1f + r.calm), j, .02f + .04f * r.calm)
            }
            9 -> { // 切れた円がつながる
                val m = 8 + 4 * j
                val f = .1f + .9f * min(1f, r.calm * 1.5f)
                val col = ringColor(s, j, f)
                if (f > .985f) part(c, radius, 0f, 1f, col, .9f, w1 * 2f, j)
                else for (k in 0 until m) {
                    val mid = (k + .5f) / m + j * .03f
                    part(c, radius, mid - f / m / 2, mid + f / m / 2, col, .35f + .55f * f, w1 * (1f + f), j * 40 + k)
                }
            }
            10 -> { // 傾く円
                val m = 120
                val k = cos(min(1.05f, .25f + 1.1f * r.calm))
                val big = radius + .06f + .03f * r.calm
                val x = cos(r.axis); val y = sin(r.axis)
                fun put(i: Int, t: Float) {
                    val p = (big) * s2
                    val u = cos(t * TAU) * p; val v = sin(t * TAU) * p * k
                    lineX[i] = cx + u * x - v * y; lineY[i] = cy + u * y + v * x
                }
                for (i in 0 until m) put(i, i / m.toFloat())
                val col = ringColor(s, j, .3f + .7f * r.calm)
                curve(c, m, true, col, .6f + .35f * r.calm, w1 * (1f + r.calm), j)
                put(0, r.orbit)
                ink(fillP, col, 1f)
                c.drawCircle(lineX[0], lineY[0], s2 * (.01f + .014f * r.calm), fillP)
            }
            11 -> if (j == 0) tree(c, s, r)
            12 -> if (j == 0) playlist(c, r)
            13 -> swellRing(c, s, r, j)
        }
    }

    /** 音名の縦幅：円の1周を12の音に分け、鳴っている所だけ上下にふくらませる。ふくらみは、その場で震える */
    private fun swellRing(c: Canvas, s: Sheet, r: Ring, j: Int) {
        val n = s.rings.size
        val radius = r.rNow - if (bars) .011f else 0f
        val room = if (n < 2) .4f else if (bars) s.rings[1].r - s.rings[0].r else wideAt(1, n) - wideAt(0, n)
        val high = min(.24f, room * 1.15f) // いちばんふくらんだときの縦幅
        if (look == 5) part(c, radius, 0f, 1f, if (fixed) part(j) else pale, .5f, w1 * .7f, j * 53) else base(c, radius, .3f)
        val m = ScoreMap.BINS
        val each = m / 12
        for (k in 0 until 12) {
            val v = r.swell[k]
            if (v < .03f) continue
            val shake = 1f + .2f * sin(clock * TAU * (2.6f + .22f * k) + j * 2f)
            val col = ringColor(s, j, .25f + .75f * v)
            val alpha = .6f + .4f * v
            if (look == 5) {
                for (i in -each / 2 until each * 3 / 2) {
                    val h = v * hill((i + .5f) / each) * shake
                    if (h < .03f) continue
                    val at = ((k * each + i + .5f) / m + 1f) % 1f
                    val g = ticks[0]
                    val seed = j * 977 + k * 61 + i * 37
                    for (q in 0 until 4 + (h * 34f).toInt()) {
                        if (tickN[0] + 2 > g.size) break
                        val a = (at + (noise[(seed + q * 2) and 1023] - .5f) / m * 1.6f) * TAU - TAU / 4
                        val p = (radius + (noise[(seed + q * 2 + 1) and 1023] - .5f) * h * high) * s2
                        g[tickN[0]++] = cx + cos(a) * p
                        g[tickN[0]++] = cy + sin(a) * p
                    }
                }
                flush(c, 0, col, alpha)
                continue
            }
            // 粒でないときは、外側のふち→内側のふち とたどった形を塗る
            path.rewind()
            path.fillType = Path.FillType.WINDING
            val a0 = -each / 2; val a1 = each * 3 / 2
            for (q in 0 until (a1 - a0) * 2 + 2) {
                val out = q <= a1 - a0
                val i = if (out) a0 + q else a1 - (q - (a1 - a0) - 1)
                val at = ((k * each + i).toFloat() / m + 1f) % 1f
                val h = v * hill(i.toFloat() / each) * shake * high / 2
                val a = at * TAU - TAU / 4
                val p = (radius + if (out) h else -h) * s2
                if (q == 0) path.moveTo(cx + cos(a) * p, cy + sin(a) * p) else path.lineTo(cx + cos(a) * p, cy + sin(a) * p)
            }
            path.close()
            ink(fillP, col, alpha * .45f)
            c.drawPath(path, fillP)
            ink(stroke, col, 1f)
            strokes(alpha, w1) { c.drawPath(path, stroke) }
        }
    }

    /** 音名1つ分のふくらみの形。t＝0.5 が真ん中で、となりの音へ少しかかる */
    private fun hill(t: Float): Float {
        val u = abs(t - .5f) / .85f
        return if (u >= 1f) 0f else (.5f + .5f * cos(u * TAU / 2)).let { it * sqrt(it) }
    }

    /** まるい五線譜：12時がいま。音符は左回りに流れ、1周する前に薄れる */
    private fun staff(c: Canvas, r: Ring) {
        val gap = .038f
        val low = .5f + r.out
        for (k in 0 until 5) base(c, low + gap * k, .45f)
        for (q in song) {
            val from = 1f - (clock - q.at) / STAFF_SEC * .94f
            val to = 1f - (clock - q.end) / STAFF_SEC * .94f
            val fade = min(1f, ((to - .06f) * 5f).coerceIn(0f, 1f))
            if (fade <= 0f) continue
            val p = low + gap * (2f + ((q.midi - middle) / 3.4f).coerceIn(-3f, 3f))
            val col = step(pal, ((q.midi - middle) / 20f + .5f).coerceIn(0f, 1f))
            if (to - from > .008f) part(c, p, max(.06f, from), to, col, .5f * fade, w1 * 1.4f, q.midi)
            val a = max(.06f, from) * TAU - TAU / 4
            val d = (p) * s2
            ink(fillP, col, fade)
            c.drawCircle(cx + cos(a) * d, cy + sin(a) * d, s2 * .019f, fillP)
        }
        ink(stroke, bright, .7f)
        stroke.strokeWidth = w1
        c.drawLine(cx, cy - s2 * (low - .025f), cx, cy - s2 * (low + gap * 4 + .03f), stroke)
    }

    /** 年輪：聴いた回数だけ輪がある。いちばん外は、いま聴いている分で、曲の進みに合わせて伸びる */
    private fun tree(c: Canvas, s: Sheet, r: Ring) {
        val done = max(0, ScoreOpts.plays(context, s.title) - if (counted && playingTitle == s.title) 1 else 0)
        val shown = min(done, 40)
        val gap = min(.02f, .26f / (shown + 1))
        val odd = abs(s.title.hashCode() % 100) / 16f
        var radius = .47f + min(r.out, .18f)
        for (k in 0..shown) {
            val last = k == shown
            val m = if (last) (songFrac * 180).toInt() + 1 else 180
            val no = done - shown + k + 1
            for (i in 0 until m) {
                val a = i * TAU / 180 - TAU / 4
                val p = (radius + gap * (.45f * sin(a * 3 + odd + k * .06f) + .3f * sin(a * 7 + odd * 2))) * s2
                lineX[i] = cx + cos(a) * p; lineY[i] = cy + sin(a) * p
            }
            // 5回ごとに濃い輪にして、数えやすくする
            val mark = no % 5 == 0
            val col = if (last) trio[0] else if (mark) trio[1] else ScoreColors.mix(trio[2], pale, .4f)
            curve(c, m, !last, col, if (last) .95f else if (mark) .85f else .5f, w1 * if (last) 1.5f + r.mean * 3f else if (mark) 1.5f else .8f, k)
            radius += gap * (1f + .35f * sin(k * 2.3f + odd))
        }
    }

    /** プレイリストの輪：曲の長さに合わせて1周を分ける。いまの曲だけ太く、進んだ分を明るくする */
    private fun playlist(c: Canvas, r: Ring) {
        val n = queue.size
        val radius = .53f + r.out
        if (n == 0 || queueAt !in 0 until n) { base(c, radius, .3f); return }
        // 曲が多いと、いまの曲が見えないほど細くなるので、少なくともこの幅はとる
        val least = .035f
        val total = queue.sum().coerceAtLeast(1f)
        val own = max(queue[queueAt] / total, least)
        val rest = (1f - own) / max(1f, total - queue[queueAt])
        val gap = if (n <= 60) min(.006f, .25f / n) else 0f
        val grey = pale
        var at = 0f
        var mine = 0f
        if (n <= 60) for (k in 0 until n) {
            val w = if (k == queueAt) own else queue[k] * rest
            if (k == queueAt) mine = at
            else part(c, radius, at + gap / 2, at + max(gap / 2 + .001f, w - gap / 2), if (k < queueAt) trio[1] else grey, if (k < queueAt) .8f else .35f, w1 * 1.8f, k)
            at += w
        } else {
            for (k in 0 until queueAt) mine += queue[k] * rest
            if (mine > .004f) part(c, radius, 0f, mine - .004f, trio[1], .8f, w1 * 1.8f, 1)
            if (mine + own < .996f) part(c, radius, mine + own + .004f, 1f, grey, .35f, w1 * 1.8f, 2)
        }
        val a = mine + gap / 2 + .004f
        val b = mine + own - gap / 2 - .004f
        val wide = w1 * (4f + 4f * r.mean)
        part(c, radius, a, b, trio[0], .45f, wide, 3)
        if (songFrac > .01f) part(c, radius, a, a + (b - a) * songFrac, bright, .95f, wide, 4)
    }

    /** 線の長さ・向き・色を決める */
    /** 「音名の縦幅」「円にまとう」で縦棒が透明のとき、空いた所いっぱいに広げた輪の場所 */
    private fun wideAt(j: Int, n: Int) = when {
        sway != 0 -> if (n < 2) .6f else .5f + .26f * j / (n - 1) // 大きくなる分を空けておく
        n < 2 -> .7f
        else -> .545f + .31f * j / (n - 1)
    }

    private fun place(s: Sheet) {
        val n = s.rings.size
        val wide = !bars && (ringUse == 13 || link == 8)
        // 円の大きくなり方。内側の円が外側を追い越さず、画面からもはみ出さないようにする
        fun stretch(at: (Int) -> Float, put: (Int, Float) -> Unit) {
            val gap = if (n < 2) 0f else (at(1) - at(0)) * if (link == 8) .85f else .5f
            var last = 0f
            for (j in 0 until n) {
                var p = at(j)
                if (sway != 0) p = max(p + s.rings[j].grow * swaySize * .45f, last + gap).coerceAtMost(.93f - gap * (n - 1 - j))
                last = p
                put(j, p)
            }
        }
        val roots = FloatArray(n)
        stretch({ s.rings[it].r + .022f * s.rings[it].mean }) { j, p -> roots[j] = p; s.rings[j].rNow = p; s.rings[j].out = p - s.rings[j].r }
        wrapHigh = if (n < 2) .1f else min(.1f, .62f * if (wide) wideAt(1, n) - wideAt(0, n) else s.rings[1].r - s.rings[0].r)
        if (wide) stretch({ wideAt(it, n) }) { j, p -> s.rings[j].rNow = p }
        s.rings.forEachIndexed { j, r ->
            // 円を広げても、縦棒の場所（＝つなぎの形）は変えない
            val root = min(roots[j], .8f)
            val turnBy = if (turn == 0) 0f else if (turn == 2 && j % 2 == 1) -rot else rot
            r.turn = turnBy
            for (q in r.lines) {
                val room = .97f - root - q.rest
                val y = r.len * .8f * max(-.08f, q.x) * reach / room
                val o = if (y < .75f) y else .75f + .25f * tanh((y - .75f) * 4)
                q.a = q.angle + turnBy
                q.inner = root - .03f
                q.outer = root + q.rest + room * o
                q.px = cx + s2 * q.outer * cos(q.a)
                q.py = cy + s2 * q.outer * sin(q.a)
                q.zz = if (shape == 3) .4f + q.z * .6f else q.z
                q.bar = when (shape) { 0 -> (1 - s.soft) * .62f + .3f * q.z; 1 -> .3f; 2 -> .7f; else -> 1f }
                q.color = colorOf(q, j)
            }
        }
    }

    /** 選んだ「線の見た目」で、線を1本引く。濃さと太さを変えて重ねると、光がにじんで見える */
    private inline fun strokes(alpha: Float, w: Float, draw: () -> Unit) {
        val set = PASSES[look]
        var i = 0
        while (i < set.size) {
            stroke.strokeWidth = max(1f, w * set[i])
            stroke.alpha = (alpha.coerceIn(0f, 1f) * set[i + 1] * 255).toInt()
            draw()
            i += 2
        }
    }

    private fun seg(c: Canvas, a: Float, p: Float, e: Float, off: Float) {
        val x = cos(a); val y = sin(a)
        c.drawLine(cx + (x * p - y * off) * s2, cy + (y * p + x * off) * s2, cx + (x * e - y * off) * s2, cy + (y * e + x * off) * s2, stroke)
    }

    /** 線の根元（t＝0）から先（t＝1）までの濃さ */
    private fun thin(t: Float) = when (fade) { 0 -> 1f; 1 -> 1f - .7f * t; else -> if (t < .5f) 1f - .6f * t else 1.4f * (1f - t) }

    private fun spoke(c: Canvas, q: Line, r1: Float) {
        val on = q.now
        val size = .25f + .75f * on
        val alpha = .66f + .34f * on
        val w = w1 * (1 + 1.3f * on)
        val x = cos(q.a); val y = sin(q.a)
        val x0 = cx + s2 * q.inner * x; val y0 = cy + s2 * q.inner * y
        if (look == 5) { // 砂粒：線の形によらず、粒だけで描く
            sand(c, x0, y0, q.px, q.py, q.color, alpha, 40 + (50 * on).toInt(), s2 * (.006f + .012f * on), (q.z * 997).toInt(), true)
            return
        }
        ink(stroke, q.color, 1f)
        if (fade > 0) stroke.shader = LinearGradient(
            x0, y0, q.px, q.py,
            intArrayOf(q.color, ColorUtils.setAlphaComponent(q.color, (thin(.5f) * 255).toInt()), ColorUtils.setAlphaComponent(q.color, (thin(1f) * 255).toInt())),
            null, Shader.TileMode.CLAMP
        )
        if (q.bar <= .62f) {
            when (look) {
                3 -> { // 筆：先細りの形を塗る
                    val a = w * 1.4f; val b = w * .2f
                    path.rewind()
                    path.fillType = Path.FillType.WINDING
                    path.moveTo(x0 - y * a, y0 + x * a)
                    path.lineTo(q.px - y * b, q.py + x * b)
                    path.lineTo(q.px + y * b, q.py - x * b)
                    path.lineTo(x0 + y * a, y0 - x * a)
                    path.close()
                    ink(fillP, q.color, alpha)
                    fillP.shader = stroke.shader
                    c.drawPath(path, fillP)
                    fillP.shader = null
                }
                4 -> { // 点の列：間かくは同じで、伸びると点が増える
                    val len = s2 * (q.outer - q.inner)
                    val gap = s2 * .021f
                    var d = 0f
                    while (d < len) {
                        ink(fillP, q.color, alpha * thin(d / len))
                        c.drawCircle(x0 + x * d, y0 + y * d, w * .8f, fillP)
                        d += gap
                    }
                }
                else -> strokes(alpha, w) { seg(c, q.a, q.inner, q.outer, 0f) }
            }
            stroke.shader = null
            val tip = alpha * thin(1f)
            if (look == 3 || tip <= 0f) return
            val col = if (role == 4) part(2) else q.color
            val r = s2 * (.008f + .012f * size)
            if (look == 2) {
                ink(fillP, col, tip * .12f); c.drawCircle(q.px, q.py, r * 2.6f, fillP)
                ink(fillP, col, tip * .22f); c.drawCircle(q.px, q.py, r * 1.6f, fillP)
            }
            ink(fillP, col, if (look == 1) tip * .6f else tip)
            c.drawCircle(q.px, q.py, if (look == 0) r else r * .7f, fillP)
            return
        }
        val b = .009f + .008f * size
        strokes(alpha, w) {
            seg(c, q.a, r1, q.outer, -b)
            seg(c, q.a, r1, q.outer, b)
            seg(c, q.a, q.inner, r1, 0f)
            for (k in 0..1) {
                val p = if (k == 0) r1 + .006f else q.outer
                c.drawLine(cx + (x * p + y * b * 2) * s2, cy + (y * p - x * b * 2) * s2, cx + (x * p - y * b * 2) * s2, cy + (y * p + x * b * 2) * s2, stroke)
            }
            if (q.bar > .78f && q.zz > .35f) {
                var p = r1 + .024f
                while (p < q.outer - .01f) {
                    c.drawLine(cx + (x * p + y * b) * s2, cy + (y * p - x * b) * s2, cx + (x * (p + .012f) - y * b) * s2, cy + (y * (p + .012f) + x * b) * s2, stroke)
                    p += .02f
                }
            }
        }
        stroke.shader = null
    }

    /**
     * 2点の間に粒を散らす。粒の並びは seed で決まっていて、線が伸びると粒の間も伸びる（湧いたり、横に揺れたりしない）。
     * out なら根元に粒を集め、先をまばらにする
     */
    private fun sand(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, color: Int, alpha: Float, count: Int, wide: Float, seed: Int, out: Boolean) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = max(1f, hypot(dx, dy))
        val n = min(count, GRAINS)
        grainN.fill(0)
        for (i in 0 until n) {
            val u = noise[(seed + i * 3) and 1023]
            val t = if (out) u.pow(if (fade == 2) 1.7f else 1.25f) else u
            // 2つの乱数の差：真ん中に多く、端に少ない
            val side = (noise[(seed + i * 3 + 1) and 1023] - noise[(seed + i * 3 + 2) and 1023]) * wide * if (out) .6f + t else 1f
            val k = if (!out) 1 else min(2, (t * 3).toInt())
            val g = grains[k]
            g[grainN[k]++] = x0 + dx * t - dy / len * side
            g[grainN[k]++] = y0 + dy * t + dx / len * side
        }
        for (k in 0..2) {
            if (grainN[k] == 0) continue
            ink(stroke, color, alpha * if (out) thin(k * .33f + .17f) else .8f)
            stroke.strokeWidth = max(1.5f, w1 * (1f - .14f * k))
            c.drawPoints(grains[k], 0, grainN[k], stroke)
        }
    }

    private fun tie(c: Canvas, a: Line, b: Line, alpha: Float, k: Float = 1f) =
        join(c, a.px, a.py, b.px, b.py, if (role == 4) part(1) else ScoreColors.mix(a.color, b.color, .5f), alpha, k, ((a.z + b.z) * 499).toInt())

    /** つなぎの線を1本引く */
    private fun join(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, color: Int, alpha: Float, k: Float, seed: Int) {
        val a = alpha * FADE_LINK[fade]
        if (look == 5) {
            sand(c, x0, y0, x1, y1, color, a, (hypot(x1 - x0, y1 - y0) / s2 * 45).toInt() + 3, s2 * .006f, seed, false)
            return
        }
        ink(stroke, color, 1f)
        strokes(a, w1 * k) { c.drawLine(x0, y0, x1, y1, stroke) }
    }

    /**
     * 鳴っている線どうしを互いに結ぶ。濃さは曲の音量（bond）で変わる：
     * 大きいと濃く太い線、小さいと、砂粒なら粒が減ってほどけ、線なら細く淡くなる。
     */
    private fun chords(c: Canvas, s: Sheet) {
        val on = s.rings.flatMap { it.lines }.filter { it.tied > .02f }
        for (i in on.indices) for (k in 0 until i) {
            val a = on[i]; val b = on[k]
            val alpha = min(a.tied, b.tied) * min(1f, .3f + .85f * bond)
            if (alpha < .05f) continue
            if (look != 5) { tie(c, a, b, alpha, (.45f + .55f * bond) * (1 + max(a.now, b.now))); continue }
            val col = if (role == 4) part(1) else ScoreColors.mix(a.color, b.color, .5f)
            val n = (hypot(b.px - a.px, b.py - a.py) / s2 * (34f + 150f * bond) * (.25f + .75f * min(a.tied, b.tied))).toInt() + 3
            sand(c, a.px, a.py, b.px, b.py, col, min(1f, alpha * 1.25f) * FADE_LINK[fade], n, s2 * (.02f - .012f * bond), ((a.z + b.z) * 499).toInt(), false)
        }
    }

    /** 外側の線を、ひとつ内側の輪のいちばん近い2本と結ぶ */
    private fun across(c: Canvas, s: Sheet) {
        for (j in 1 until s.rings.size) for (q in s.rings[j].lines) {
            var a: Line? = null; var b: Line? = null
            var ca = -2f; var cb = -2f
            for (o in s.rings[j - 1].lines) {
                val v = cos(o.a - q.a)
                if (v > ca) { b = a; cb = ca; a = o; ca = v } else if (v > cb) { b = o; cb = v }
            }
            a?.let { tie(c, q, it, .3f + .6f * max(q.now, it.now)) }
            b?.let { tie(c, q, it, .3f + .6f * max(q.now, it.now)) }
        }
    }

    private fun links(c: Canvas, s: Sheet, r: Ring, j: Int) {
        val l = r.lines
        val n = l.size
        fun pairs(k: Int) { for (i in 0 until n) { val e = l[(i + k) % n]; tie(c, l[i], e, .45f + .5f * max(l[i].now, e.now)) } }
        when {
            link == 4 -> {
                path.rewind()
                path.fillType = Path.FillType.EVEN_ODD
                l.forEachIndexed { i, q -> if (i == 0) path.moveTo(q.px, q.py) else path.lineTo(q.px, q.py) }
                path.close()
                path.addCircle(cx, cy, s2 * r.rNow, Path.Direction.CW)
                val alpha = (.16f + .3f * min(1f, r.mean * 1.6f)) * FADE_LINK[fade]
                if (role == 0 || role == 4) ink(fillP, if (role == 4) part(1) else part(j), alpha)
                else {
                    fillP.color = Color.BLACK
                    fillP.shader = SweepGradient(cx, cy, IntArray(n + 1) { l[it % n].color }, FloatArray(n + 1) {
                        if (it == n) 1f else ((l[it].angle - l[0].angle) / TAU).coerceIn(0f, 1f)
                    }).apply {
                        m.setRotate(Math.toDegrees(l[0].a.toDouble()).toFloat(), cx, cy)
                        setLocalMatrix(m)
                    }
                    fillP.alpha = (alpha * 255).toInt()
                }
                c.drawPath(path, fillP)
                fillP.shader = null
                pairs(1)
            }
            link == 1 || (link == 7 && s.rings.size < 2) -> pairs(1)
            link == 5 -> pairs(max(2, (n / 5f).roundToInt()))
            link == 0 || link == 2 -> {
                val soft = if (link == 2) 1f else s.soft
                for (i in 0 until n) {
                    val q = l[i]
                    val e = l[(i + 1) % n]
                    val b = e.a + if (i == n - 1) TAU else 0f
                    val wide = abs(b - q.a)
                    val col = if (role == 4) part(1) else q.color
                    val alpha = (.5f + .45f * max(q.now, e.now)) * linkAlpha
                    if (soft > .5f || (soft > .25f && q.zz > .5f)) {
                        if (q.zz > .05f && wide < 2.2f) wave(c, q, e, b, soft, col, alpha * FADE_LINK[fade])
                    } else if (wide < 1.1f && q.zz < .75f) {
                        val seed = (q.z * 499).toInt()
                        join(c, q.px, q.py, e.px, e.py, col, alpha, 1f, seed)
                        if (e.zz > .5f) join(c, e.px, e.py, cx + s2 * .56f * cos(q.a), cy + s2 * .56f * sin(q.a), col, alpha, 1f, seed + 77)
                    }
                }
            }
        }
    }

    /** となりの線まで、波とふくらみでつなぐ */
    private fun wave(c: Canvas, q: Line, e: Line, b: Float, soft: Float, col: Int, alpha: Float) {
        val loud = if (playing) levels.env * gain else 0f
        val wide = abs(b - q.a)
        val n = max(.5f, (wide * (1.1f + q.zz * 1.5f)).roundToInt().toFloat())
        val am = min(.055f, .09f * wide) * (.6f + q.zz * .6f) * (.7f + loud)
        val fat = if (wide > .2f && q.zz > .25f) (.035f + .07f * loud) * soft * min(1f, loud * 3f) else 0f
        path.rewind()
        path.fillType = Path.FillType.WINDING
        val steps = 24
        for (i in 0..steps) {
            val f = i / steps.toFloat()
            val a = q.a + (b - q.a) * f
            val p = min(.985f, q.outer + (e.outer - q.outer) * f * f * (3 - 2 * f) + sin(f * PI.toFloat()) * sin(f * TAU * n + q.zz * 6) * am)
            val x = cx + s2 * p * cos(a)
            val y = cy + s2 * p * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        ink(stroke, col, 1f)
        strokes(alpha, w1) { c.drawPath(path, stroke) }
        if (fat <= .002f) return
        for (i in steps downTo 0) {
            val f = i / steps.toFloat()
            val a = q.a + (b - q.a) * f
            val p = min(.985f, q.outer + (e.outer - q.outer) * f * f * (3 - 2 * f) + sin(f * PI.toFloat()) * sin(f * TAU * n + q.zz * 6) * am) -
                fat * if (f > .3f && f < .7f) sin((f - .3f) / .4f * PI.toFloat()).pow(1.5f) else 0f
            path.lineTo(cx + s2 * p * cos(a), cy + s2 * p * sin(a))
        }
        path.close()
        ink(fillP, col, if (look == 0) alpha else alpha * .5f)
        c.drawPath(path, fillP)
    }

    private fun jacket(c: Canvas) {
        val b = picture() ?: Art.scene(sceneIndex(title), 600)
        val r = s2 * .4f
        if (shaderFor !== b) {
            shaderFor = b
            shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        rect.set(cx - r, cy - r, cx + r, cy + r)
        coverMatrix(b, rect, m)
        if (turn == 4) m.postRotate(Math.toDegrees(rot.toDouble()).toFloat(), cx, cy)
        shader?.setLocalMatrix(m)
        bmpPaint.shader = shader
        c.drawCircle(cx, cy, r, bmpPaint)

        // ふちの細い輪
        stroke.strokeWidth = r * .035f
        rect.inset(-r * .075f, -r * .075f)
        ink(stroke, bright, .25f)
        c.drawCircle(cx, cy, r * 1.075f, stroke)
        if (ringTimer) {
            ink(stroke, accent, 1f)
            if (timerFrac < .998f) c.drawArc(rect, -90f + 360f * timerFrac, 360f * (1 - timerFrac), false, stroke)
        } else {
            ink(stroke, bright, 1f)
            if (songFrac > .002f) c.drawArc(rect, -90f, 360f * songFrac, false, stroke)
        }
    }

    // 砂粒の置き場所を決める乱数（いつも同じ並び）と、濃さ3段ぶんの座標
    private val noise = java.util.Random(7).let { r -> FloatArray(1024) { r.nextFloat() } }
    private val grains = Array(3) { FloatArray(GRAINS * 2) }
    private val grainN = IntArray(3)

    private companion object {
        const val GRAINS = 340
        const val LEVELS = 8
        const val WRAP = 480 // 「円にまとう」糸の、1周の細かさ
        const val SPLIT = 6 // 輪の受け持つ高さを、いくつに分けて見るか
        const val TRAIL = 200
        const val TRAIL_SEC = 10f
        const val STAFF_SEC = 14f
        // 線の見た目ごとの重ね方：太さの倍率、濃さの倍率、…（筆・点・砂粒では、つなぎの線や棒に使う）
        val PASSES = arrayOf(
            floatArrayOf(1f, 1f), floatArrayOf(.5f, .5f), floatArrayOf(7f, .09f, 3.4f, .16f, 1.1f, .65f),
            floatArrayOf(.7f, .6f), floatArrayOf(.6f, .45f), floatArrayOf(.6f, .5f)
        )
        // 外へ薄くしたときの、つなぎの線と輪の濃さ
        val FADE_LINK = floatArrayOf(1f, .6f, .3f)
        val FADE_RING = floatArrayOf(1f, .85f, .7f)
        const val TAU = (2 * PI).toFloat()
        // 1本の動き方（きびきび・ばね・ゆったり・はじく）：引く強さと、伸びるとき・縮むときのブレーキ
        val PULL = floatArrayOf(1100f, 380f, 46f, 3000f)
        val DRAG_UP = floatArrayOf(30f, 9f, 12f, 80f)
        val DRAG_DOWN = floatArrayOf(19f, 6f, 9f, 24f)
    }
}
