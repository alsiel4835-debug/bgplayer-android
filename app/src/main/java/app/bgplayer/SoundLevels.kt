package app.bgplayer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 流れている音を、低い音から高い音まで BANDS 段の強さに分ける（SoundTap の写しを読む）。
 * 曲ごとの音量や楽器の違いは、段ごとに「ふだんの強さ」と「強いときの強さ」を覚えて、そろえる。
 */
class SoundLevels {
    companion object {
        const val BANDS = 96
        private const val N = 2048
        private const val HOP = 512
        private const val ROWS = 64
    }

    private val cosT = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    private val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
    private val buf = FloatArray(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val mag = FloatArray(N / 2)
    private val edge = FloatArray(BANDS + 1)
    private var edgeRate = 0
    private val spec = FloatArray(BANDS)
    private val prev = FloatArray(BANDS)
    private val partPower = FloatArray(ScoreMap.PARTS)
    private val rows = Array(ROWS) { FloatArray(BANDS) }
    private val low = FloatArray(BANDS) { 70f }
    private val high = FloatArray(BANDS) { 170f }
    // 「小さな強弱を大きく見せる」用：直前の数秒だけを基準にしたもの
    private val lowNear = FloatArray(BANDS) { 70f }
    private val highNear = FloatArray(BANDS) { 170f }
    /** 小さな強弱を大きく見せる */
    var fine = false
    private var top = 40f
    private var last = -1L // 最後に調べた区切りの番号
    private var first = -1L
    private var age = 0f
    private var pos = 0.0

    /** いまの音量（0〜1）と、ふだんの音量に対する割合 */
    var env = 0f
        private set
    var push = 1f
        private set
    private var power = 0f
    private var bright = 0f
    private var powerN = 0
    /**
     * いまの激しさ（0＝ささやくような音、1＝大きくてにぎやか）。
     * level() は曲の中での強弱にそろえてあるので、曲どうしの違いはこちらで見る。数秒かけて変わる。
     */
    val energy: Float
        get() {
            val loud = ((10f * log10(power + 1e-9f) + 30f) / 17f).coerceIn(0f, 1f) // -30dB〜-13dB
            return (loud * 0.7f + bright * 0.3f).coerceIn(0f, 1f)
        }
    private var envTop = 0.05f
    private var envMean = 0.05f

    // 曲の性格（やわらかい・激しい）の見積もり
    private val flux = FloatArray(23)
    private val share = FloatArray(23)
    private val jump = FloatArray(23) // 全体の強さに対して、急に増えた分の割合
    private var fluxN = 0L
    private var fluxMean = 0f
    private var rate = 0f
    private var beats = 0f // rate のうち、はっきりした鳴り始めだけ（持続音のゆれを、速い曲と間違えないように）
    private var hard = 0f
    private var hardN = 0
    private var heard = 0f

    /** この曲を調べた秒数 */
    val heardSec get() = heard
    /** 0＝激しい、1＝静かでやわらかい */
    val soft: Float
        get() {
            val r = rate / max(0.05f, 1f - exp(-heard / 12f))
            return (1.05f - r / 7f - hard * 0.75f).coerceIn(0f, 1f)
        }

    /** 1秒あたりの音の鳴り始めの数。聴き始めの数秒は、まだ分からないので控えめに出す */
    val pace get() = beats / max(0.05f, 1f - exp(-heard / 12f)) * min(1f, heard / 3f)

    fun newSong() {
        // 前の曲が大きな音でも、静かな曲が小さく出ないようにする
        powerN = 0
        top = 2f; envTop = 0.01f; envMean = 0.01f
        rate = 0f; beats = 0f; hard = 0f; hardN = 0; heard = 0f; fluxN = 0; fluxMean = 0f; age = 0f
    }

    /** いま鳴っている所まで調べを進める。音の写しが無ければ false */
    fun update(): Boolean {
        val i = SoundTap.nowIndex()
        if (i < 0) return false
        val r = SoundTap.rate
        if (edgeRate != r) {
            edgeRate = r
            val hz = r.toFloat() / N
            for (b in 0..BANDS) edge[b] = (55.0 * (9500.0 / 55.0).pow(b.toDouble() / BANDS) / hz).toFloat()
            last = -1
        }
        pos = (i - N / 2) / HOP
        val want = floor(pos).toLong() + 1
        if (last < 0 || want - last > ROWS / 2 || want < last - 2) {
            last = want - 2
            first = want - 1
        }
        while (last < want) {
            if (!SoundTap.read((last + 1) * HOP, buf)) break
            last++
            analyse(rows[(last % ROWS).toInt()], HOP.toFloat() / r)
        }
        return last >= want - 3 && last >= first
    }

    /** 高さを ScoreMap.PARTS 段に分けたときの k 段目の、そろえていない音の強さ（1＝最大） */
    fun part(k: Int) = partPower[k]

    /** 段 b の強さ（0〜1.1）。ago 秒前の音 */
    fun level(b: Int, ago: Float = 0f): Float {
        val p = pos - ago * edgeRate / HOP
        val f = floor(p).toLong()
        if (f < first || f > last) return 0f
        val z = (p - f).toFloat()
        val a = rows[(f % ROWS).toInt()][b]
        val c = if (f + 1 <= last) rows[((f + 1) % ROWS).toInt()][b] else a
        val now = a * (1 - z) + c * z
        if (fine) return ((now - lowNear[b]) / max(20f, highNear[b] - lowNear[b])).coerceIn(0f, 1.1f).pow(1.15f)
        val v = ((now - low[b]) / max(45f, high[b] - low[b])).coerceIn(0f, 1.1f)
        return v.pow(1.35f)
    }

    private fun analyse(out: FloatArray, dt: Float) {
        var e = 0f
        for (i in 0 until N) {
            val v = buf[i]
            e += v * v
            re[i] = v * win[i]
            im[i] = 0f
        }
        fft()
        for (k in 0 until N / 2) mag[k] = hypot(re[k], im[k])
        val rms = sqrt(e / N)
        envTop = max(rms, envTop * exp(-dt / 60f)).coerceAtLeast(0.01f)
        envMean += (rms - envMean) * min(1f, dt / 8f)
        env += (rms / envTop - env) * min(1f, dt * 10f)
        push += ((rms / max(0.005f, envMean)).coerceAtMost(2.5f) - push) * min(1f, dt * 5f)

        powerN++
        // 大きくなるときは早め、静かになるときはゆっくり
        val pw = rms * rms
        power += (pw - power) * max(1f / powerN, dt / if (pw > power) 2.5f else 5f)

        top = max(2f, top * exp(-dt / 40f))
        var fl = 0f
        var sum = 0.001f
        for (q in 0 until BANDS) {
            val a = edge[q]
            val b = edge[q + 1]
            var m = 0f
            if (b - a < 1.5f) {
                val mid = (a + b) / 2
                val k = min(mid.toInt(), N / 2 - 2)
                val z = (mid - k).coerceIn(0f, 1f)
                m = mag[k] * (1 - z) + mag[k + 1] * z
            } else {
                var k = a.toInt()
                while (k < b && k < N / 2) { m = max(m, mag[k]); k++ }
            }
            if (m > top) top = m
            val g = ln(1f + m * 4f)
            if (g > prev[q]) fl += g - prev[q]
            prev[q] = g
            sum += g
            spec[q] = m
        }
        for (k in partPower.indices) {
            var s = 0f
            for (q in 2 + 86 * k / partPower.size until 2 + 86 * (k + 1) / partPower.size) s += spec[q] * spec[q]
            partPower[k] = s / (512f * 512f) // 512＝いちばん大きな純音のときの値
        }
        var all = 1f
        var hi = 0f
        for (q in 0 until BANDS) {
            val v = ((20f * log10(spec[q] / top * (1f + 0.5f * q / BANDS) + 1e-7f) + 58f) / 58f).coerceIn(0f, 1f) * 255f
            spec[q] = v
            all += v
            if (q > 62) hi += v
        }
        // となり合う3段の、いちばん強いところ。ふだんの強さ（low）と強いときの強さ（high）は少しずつ追いかける
        age += dt
        val quick = 45f * dt * (1f + 5f * exp(-age / 2f))
        for (q in 0 until BANDS) {
            val v = max(spec[q], max(spec[min(BANDS - 1, q + 1)], spec[min(BANDS - 1, q + 2)]))
            out[q] = v
            low[q] += if (v > low[q]) quick * 0.35f else -quick * 0.65f
            if (v > high[q]) high[q] += (v - high[q]) * 0.35f else high[q] -= quick * 0.05f
            high[q] = max(high[q], low[q] + 45f)
            lowNear[q] += if (v > lowNear[q]) quick * 0.8f else -quick * 1.5f
            if (v > highNear[q]) highNear[q] += (v - highNear[q]) * 0.35f else highNear[q] -= quick * 0.3f
            highNear[q] = max(highNear[q], lowNear[q] + 20f)
        }
        val share = (hi / all * 4.2f).coerceIn(0f, 1f)
        bright += (share - bright) * max(1f / powerN, dt / 5f)
        beat(fl, fl / sum, share, dt)
    }

    /** 音の鳴り始めを数えて、曲の性格を見積もる */
    private fun beat(fl: Float, rise: Float, hi: Float, dt: Float) {
        heard += dt
        val n = flux.size
        flux[(fluxN % n).toInt()] = fl
        share[(fluxN % n).toInt()] = hi
        jump[(fluxN % n).toInt()] = rise
        fluxN++
        fluxMean += (fl - fluxMean) * max(1f / fluxN, dt / 20f)
        rate *= exp(-dt / 12f)
        beats *= exp(-dt / 12f)
        if (fluxN < n) return
        val c = fluxN - 1 - n / 2
        val v = flux[(c % n).toInt()]
        var s = 0f
        for (i in 0 until n) s += flux[i]
        for (d in -2..2) if (flux[((c + d) % n).toInt()] > v) return
        if (v > s / n * 1.3f + fluxMean * 0.1f && env > 0.02f) {
            rate += 1f / 12f
            if (jump[(c % n).toInt()] > 0.1f) beats += 1f / 12f
            hardN++
            hard += (share[((c + 3) % n).toInt()] - hard) / min(hardN, 60)
        }
    }

    private fun fft() {
        var j = 0
        for (i in 1 until N) {
            var b = N shr 1
            while (j and b != 0) { j = j xor b; b = b shr 1 }
            j = j xor b
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= N) {
            val h = len / 2
            val s = N / len
            var i = 0
            while (i < N) {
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
