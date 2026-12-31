package app.bgplayer

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * いま流している音の写し（「楽譜」の絵が使う）。
 * 音はスピーカーから出る少し前にここを通るので、数秒分ためておき、鳴っている時刻の所を読む。
 * マイクも、録音の許可も使わない。絵が動いていないときは写さない。
 */
object SoundTap {
    private const val SIZE = 1 shl 17
    private val ring = FloatArray(SIZE)
    private val lock = Any()
    private var end = 0L // 次に書く位置（流れの始まりから数えた番号）
    private var valid = 0
    /** 写しの1秒あたりの数（元の音を間引いて、2万前後にしたもの） */
    @Volatile var rate = 22050
        private set
    @Volatile private var posUs = Long.MIN_VALUE
    @Volatile private var posAt = 0L
    @Volatile private var wantUntil = 0L

    private var encoding = 0
    private var channels = 0
    private var step = 1
    private var sum = 0f
    private var sumN = 0

    /** 絵が動いている間、描くたびに呼ぶ */
    fun want() { wantUntil = SystemClock.elapsedRealtime() + 1000 }

    /** いま鳴っている所の番号。わからなければ -1 */
    fun nowIndex(): Double {
        val p = posUs
        if (p == Long.MIN_VALUE) return -1.0
        val ahead = min(200L, SystemClock.elapsedRealtime() - posAt) * 1000
        return (p + ahead) * (rate / 1e6)
    }

    /** from から out の長さだけ読む。まだ無い所や、もう消えた所なら false */
    fun read(from: Long, out: FloatArray): Boolean = synchronized(lock) {
        if (from < end - valid || from + out.size > end) return false
        for (i in out.indices) out[i] = ring[((from + i) and (SIZE - 1L)).toInt()]
        true
    }

    fun position(us: Long) {
        posUs = us
        posAt = SystemClock.elapsedRealtime()
    }

    fun format(sampleRate: Int, ch: Int, enc: Int) = synchronized(lock) {
        val s = max(1, (sampleRate / 22050f).roundToInt())
        if (sampleRate / s != rate) valid = 0
        step = s
        rate = sampleRate / s
        channels = ch
        encoding = enc
        sum = 0f; sumN = 0
    }

    fun clear() = synchronized(lock) {
        valid = 0
        sum = 0f; sumN = 0
        posUs = Long.MIN_VALUE
    }

    fun write(src: ByteBuffer, ptsUs: Long) {
        if (SystemClock.elapsedRealtime() > wantUntil) {
            if (valid > 0) synchronized(lock) { valid = 0 }
            return
        }
        val b = src.duplicate().order(ByteOrder.nativeOrder())
        val bytes = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            else -> return
        }
        if (channels <= 0) return
        synchronized(lock) {
            val at = ptsUs * rate / 1_000_000
            if (valid == 0 || abs(at - end) > rate / 20) { // 曲の頭や、位置を飛ばしたとき
                end = at
                valid = 0
            }
            val frame = bytes * channels
            var p = b.position()
            val lim = b.limit()
            while (p + frame <= lim) {
                var v = 0f
                for (k in 0 until channels) {
                    val o = p + k * bytes
                    v += when (encoding) {
                        C.ENCODING_PCM_16BIT -> b.getShort(o) / 32768f
                        C.ENCODING_PCM_FLOAT -> b.getFloat(o)
                        C.ENCODING_PCM_32BIT -> b.getInt(o) / 2147483648f
                        else -> ((b.get(o + 2).toInt() shl 16) or ((b.get(o + 1).toInt() and 0xFF) shl 8) or (b.get(o).toInt() and 0xFF)) / 8388608f
                    }
                }
                sum += v / channels
                if (++sumN >= step) {
                    ring[(end and (SIZE - 1L)).toInt()] = sum / sumN
                    end++
                    if (valid < SIZE) valid++
                    sum = 0f; sumN = 0
                }
                p += frame
            }
        }
    }
}

/** 音をスピーカーへ渡す所に挟んで、通る音を SoundTap に写す。写すのに失敗しても、再生には影響させない */
@OptIn(UnstableApi::class)
private class TapSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var lastPts = Long.MIN_VALUE

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        SoundTap.format(inputFormat.sampleRate.coerceAtLeast(1), inputFormat.channelCount, inputFormat.pcmEncoding)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // 受け取ってもらえなかった音は、同じ時刻でもう一度来る。二重に写さない
        if (presentationTimeUs != lastPts) {
            lastPts = presentationTimeUs
            try {
                SoundTap.write(buffer, presentationTimeUs)
            } catch (e: Exception) {
                // 絵が動かないだけにする
            }
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        if (p != AudioSink.CURRENT_POSITION_NOT_SET) SoundTap.position(p)
        return p
    }

    override fun flush() {
        lastPts = Long.MIN_VALUE
        SoundTap.clear()
        super.flush()
    }

    override fun reset() {
        lastPts = Long.MIN_VALUE
        SoundTap.clear()
        super.reset()
    }
}

/** 標準の部品のうち、音の出口だけを TapSink で包んだもの */
@OptIn(UnstableApi::class)
class TapRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = TapSink(
        super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
            ?: DefaultAudioSink.Builder(context).build()
    )
}
