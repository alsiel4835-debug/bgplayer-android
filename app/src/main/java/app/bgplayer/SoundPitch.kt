package app.bgplayer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** 長さ n（2のべき乗）のフーリエ変換 */
class Fft(private val n: Int) {
    private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { -sin(2 * PI * it / n).toFloat() }

    fun run(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until n) {
            var b = n shr 1
            while (j and b != 0) { j = j xor b; b = b shr 1 }
            j = j xor b
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val h = len / 2
            val s = n / len
            var i = 0
            while (i < n) {
                for (k in 0 until h) {
                    val c = cosT[k * s]
                    val d = sinT[k * s]
                    val p = i + k
                    val q = p + h
                    val x = re[q] * c - im[q] * d
                    val y = re[q] * d + im[q] * c
                    re[q] = re[p] - x
                    im[q] = im[p] - y
                    re[p] += x
                    im[p] += y
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * いま鳴っている音を、音名（ド・ド#・レ…）の単位で調べる（楽譜の「音名の輪」と「まるい五線譜」が使う）。
 * 楽器や声が重なった曲では、外れることもある。
 */
class SoundPitch {
    companion object {
        /** 調べる範囲（MIDI の番号）：A1（55Hz）から64個 */
        const val LOW = 33
        const val NOTES = 64
        private const val N = 8192
    }

    private val fft = Fft(N)
    private val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
    private val buf = FloatArray(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val raw = FloatArray(NOTES)
    private var top = 1f
    private var wait = 0f

    /** 音ごとの強さ（0〜1） */
    val notes = FloatArray(NOTES)
    /** メロディーらしい音（いちばん目立つ高めの音）の MIDI 番号。なければ -1 */
    var melody = -1
        private set
    private var maybe = -1

    /** 0.07秒おきに調べる。調べたら true */
    fun update(dt: Float): Boolean {
        wait -= dt
        if (wait > 0f) return false
        wait = 0.07f
        val now = SoundTap.nowIndex()
        if (now < 0) return false
        // いまを真ん中にして読む。先の音がまだ来ていなければ、少し前を読む
        val at = now.toLong()
        if (!SoundTap.read(at - N / 2, buf) && !SoundTap.read(at - N * 3 / 4, buf) && !SoundTap.read(at - N, buf)) return false
        for (i in 0 until N) { re[i] = buf[i] * win[i]; im[i] = 0f }
        fft.run(re, im)
        val hz = SoundTap.rate.toFloat() / N
        for (k in 0 until NOTES) {
            val f = 440f * 2f.pow((LOW + k - 69) / 12f) / hz
            val a = (f * .975f).toInt().coerceIn(1, N / 2 - 2)
            val b = (f * 1.025f).toInt().coerceIn(a, N / 2 - 2)
            var m = 0f
            for (i in a..b) {
                val v = hypot(re[i], im[i])
                // 山のてっぺんだけを数える（となりの音のすそを拾わない）
                if (v > m && v >= hypot(re[i - 1], im[i - 1]) && v >= hypot(re[i + 1], im[i + 1])) m = v
            }
            raw[k] = m
        }
        top = max(3f, max(top * exp(-.07f / 6f), raw.max()))
        var best = -1
        var bestV = .22f
        for (k in 0 until NOTES) {
            // 低い音の倍音（1オクターブ上、その5度上、2オクターブ上）を差し引く
            var v = raw[k]
            if (k >= 12) v -= raw[k - 12] * .45f
            if (k >= 19) v -= raw[k - 19] * .35f
            if (k >= 24) v -= raw[k - 24] * .25f
            val x = (v / top).coerceIn(0f, 1f).pow(.7f)
            notes[k] += (x - notes[k]) * if (x > notes[k]) .75f else .3f
            if (LOW + k >= 55) {
                val w = x * (1f + .012f * (k - 22)) * if (LOW + k == melody) 1.25f else 1f
                if (w > bestV) { bestV = w; best = LOW + k }
            }
        }
        // 2回続けて同じ音なら、音が変わったとみなす
        if (best == maybe) melody = best
        maybe = best
        return true
    }

    /** 前の曲の大きさの基準を忘れる（大きな曲のあとの静かな曲が消えないように） */
    fun newSong() { top = 1f; melody = -1; maybe = -1 }

    fun fade(dt: Float) {
        for (k in notes.indices) notes[k] *= exp(-dt * 3f)
        melody = -1
    }
}
