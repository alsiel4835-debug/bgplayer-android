package app.bgplayer

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.log10
import kotlin.math.max

/**
 * 「曲の地図」：曲の長さを BINS 個に分け、聴いた所の音の強さを、高さ PARTS 段ごとに残したもの。
 * 曲名ごとにファイルへ残すので、次に聴くときは、前に聴いた所が埋まった状態で出る（1曲 約3KB、500曲まで）。
 */
class ScoreMap private constructor(private val file: File) {
    /** 強さ（0＝まだ聴いていない、1〜255＝-90dB〜0dB） */
    private val data = ByteArray(PARTS * BINS)
    private val sum = FloatArray(PARTS)
    private var count = 0
    private var bin = -1
    private var dirty = false

    init {
        try {
            if (file.length() == data.size.toLong()) file.readBytes().copyInto(data)
        } catch (e: Exception) {
            // 読めなければ、まっさらから始める
        }
    }

    /** いまの音を、曲の frac（0〜1）の所に書く。power(k) は高さ k 段目の強さ（1＝最大） */
    fun add(frac: Float, power: (Int) -> Float) {
        val b = (frac * BINS).toInt().coerceIn(0, BINS - 1)
        if (b != bin) {
            // 短い曲では位置が飛び飛びに届くので、少しの抜けは同じ値で埋める
            val gap = b - bin
            if (bin >= 0 && count > 0 && gap in 2..4) for (x in bin + 1 until b) for (k in 0 until PARTS) data[k * BINS + x] = data[k * BINS + bin]
            bin = b
            count = 0
            sum.fill(0f)
        }
        count++
        for (k in 0 until PARTS) {
            sum[k] += power(k)
            val db = 10f * log10(sum[k] / count + 1e-9f)
            data[k * BINS + b] = (1 + (db + 90f) / 90f * 254f).toInt().coerceIn(1, 255).toByte()
        }
        dirty = true
    }

    /** groups 個に分けたうちの j 番目の、曲全体の強さ（0〜1、まだ聴いていない所は -1）を out に入れる */
    fun read(j: Int, groups: Int, out: FloatArray) {
        val a = PARTS * j / groups
        val z = max(a + 1, PARTS * (j + 1) / groups)
        var hi = 0f
        var lo = 255f
        for (x in 0 until BINS) {
            var m = 0
            for (k in a until z) m = max(m, data[k * BINS + x].toInt() and 255)
            out[x] = if (m == 0) -1f else m.toFloat()
            if (m > 0) { if (m > hi) hi = m.toFloat(); if (m < lo) lo = m.toFloat() }
        }
        // この曲の、この高さの中での大小にそろえる。差は少なくとも 20dB ぶんあるものとして見る
        val span = (hi - lo).coerceIn(56f, 100f)
        for (x in 0 until BINS) if (out[x] >= 0) out[x] = (1f - (hi - out[x]) / span).coerceIn(0f, 1f)
    }

    fun save() {
        bin = -1
        if (!dirty) return
        dirty = false
        val copy = data.copyOf()
        io.execute {
            try {
                val dir = file.parentFile!!
                dir.mkdirs()
                val tmp = File(dir, file.name + ".tmp")
                tmp.writeBytes(copy)
                tmp.renameTo(file)
                dir.listFiles()?.takeIf { it.size > 500 }?.sortedBy { it.lastModified() }?.take(50)?.forEach { it.delete() }
            } catch (e: Exception) {
                // 残せなくても、絵には影響しない
            }
        }
    }

    companion object {
        const val PARTS = 12
        const val BINS = 240
        private val io = Executors.newSingleThreadExecutor()
        private val open = object : LinkedHashMap<String, ScoreMap>(8, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ScoreMap>?): Boolean {
                if (size <= 6) return false
                e?.value?.save()
                return true
            }
        }

        fun of(c: Context, title: String): ScoreMap = open.getOrPut(title) {
            ScoreMap(File(File(c.filesDir, "scoremap"), Integer.toHexString(title.hashCode()) + "_" + title.length))
        }
    }
}
