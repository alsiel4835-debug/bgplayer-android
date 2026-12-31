package app.bgplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.PathParser

/**
 * プレイリストに付けられる「絵」。曲のジャケットの代わりに出す、曲が変わっても同じままの風景。
 * 絵はファイルを持たず、縦横150の座標で書いた下の命令から描く（どの大きさでもぼけない）。
 *
 * 命令（1行に1つ、奥から順に）
 *   G x y w h 上の色 下の色        縦のグラデーション
 *   R x y w h 色 濃さ 角丸          四角
 *   C x y 半径 色 濃さ              円
 *   P 色 濃さ 線の太さ パス          太さ0なら塗りつぶし
 */
class Scenery(val key: String, val label: String, val tint: Tint, private val art: String) {
    private var cached: Bitmap? = null

    fun bitmap(px: Int): Bitmap {
        synchronized(this) { cached?.let { if (it.width == px) return it } }
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(px / 150f, px / 150f)
        for (line in art.trimIndent().lines()) draw(c, line.trim())
        // 大きいほう（再生中の画面用）だけを覚えておく
        if (px >= 600) synchronized(this) { cached = b }
        return b
    }

    private fun draw(c: Canvas, line: String) {
        if (line.isEmpty()) return
        val t = line.split(' ')
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun n(i: Int) = t[i].toFloat()
        fun col(i: Int) = (0xFF000000L or t[i].toLong(16)).toInt()
        fun fill(i: Int) {
            p.color = col(i)
            p.alpha = (n(i + 1) * 255).toInt()
        }
        when (t[0]) {
            "G" -> {
                p.shader = LinearGradient(0f, n(2), 0f, n(2) + n(4), col(5), col(6), Shader.TileMode.CLAMP)
                c.drawRect(n(1), n(2), n(1) + n(3), n(2) + n(4), p)
            }
            "R" -> {
                fill(5)
                c.drawRoundRect(RectF(n(1), n(2), n(1) + n(3), n(2) + n(4)), n(7), n(7), p)
            }
            "C" -> {
                fill(4)
                c.drawCircle(n(1), n(2), n(3), p)
            }
            "P" -> {
                fill(1)
                if (n(3) > 0f) {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = n(3)
                    p.strokeCap = Paint.Cap.ROUND
                }
                c.drawPath(PathParser.createPathFromPathData(t.drop(4).joinToString(" ")), p)
            }
        }
    }

    companion object {
        fun of(key: String?): Scenery? = if (key.isNullOrEmpty()) null else ALL.firstOrNull { it.key == key }

        /** いま出す絵（ジャケットのままなら null）。何で決めるかは Lab.PIC による */
        fun current(c: Context): Scenery? = of(Lab.picKey(c) {
            val id = Prefs.queueList(c)
            if (id < 0) null else PlaylistStore.load(c).firstOrNull { it.id == id }?.pic
        })

        val ALL = listOf(
            Scenery("lake", "夜の湖", Tint(0xFF12293A.toInt(), 0xFF2B5266.toInt(), 0xFF1E4152.toInt()), """
                G 0 0 150 100 0e2230 2a5a70
                C 24 18 0.6 eef3f5 0.8
                C 52 30 0.5 eef3f5 0.6
                C 70 12 0.7 eef3f5 0.8
                C 38 44 0.5 eef3f5 0.5
                C 134 20 0.6 eef3f5 0.7
                C 84 38 0.5 eef3f5 0.5
                C 12 36 0.5 eef3f5 0.6
                C 104 42 26 f4efdc 0.06
                C 104 42 21 f4efdc 0.09
                C 104 42 15.5 f4efdc 1
                P 24495c 1 0 M0 86 L22 62 L40 76 L66 50 L92 80 L116 58 L150 84 V104 H0 Z
                P 173747 1 0 M0 98 L30 78 L58 94 L88 74 L120 96 L150 82 V106 H0 Z
                G 0 100 150 50 173a4a 081722
                P 0f2937 1 0 M0 100 H150 V101.5 C120 104 100 101 74 103 C48 105 24 101 0 103 Z
                R 88 107 32 1.6 f4efdc 0.75 0.8
                R 92 113 24 1.6 f4efdc 0.6 0.8
                R 96 119.5 17 1.6 f4efdc 0.45 0.8
                R 99 126.5 11 1.6 f4efdc 0.32 0.8
                R 102 134 6 1.6 f4efdc 0.2 0.8
                R 8 116 26 0.8 eef3f5 0.12 0.4
                R 40 128 30 0.8 eef3f5 0.1 0.4
                R 118 122 24 0.8 eef3f5 0.1 0.4
                R -10 93 92 5 eef3f5 0.09 2.5
                R 60 97 110 4 eef3f5 0.07 2
                P 081722 1 0 M0 150 V126 C3 127 4 131 5 135 C7 128 9 122 12 118 C12 126 11 131 13 136 C16 131 19 128 23 127 C20 133 19 140 20 150 Z
            """),
            Scenery("rain", "雨の窓", Tint(0xFF1E2632.toInt(), 0xFF4A5568.toInt(), 0xFF35414F.toInt()), """
                G 0 0 150 150 566579 2c3646
                R 6 70 20 80 3a4657 1 0
                R 52 60 18 90 3a4657 1 0
                R 104 74 24 76 3a4657 1 0
                R 0 96 22 54 28313f 1 0
                R 25 78 25 72 242d3a 1 0
                R 56 100 24 50 28313f 1 0
                R 83 70 24 80 242d3a 1 0
                R 110 92 40 58 28313f 1 0
                R 30 85 4 5 f2c879 0.95 0.5
                R 39 85 4 5 f2c879 0.35 0.5
                R 30 97 4 5 f2c879 0.3 0.5
                R 39 109 4 5 f2c879 0.9 0.5
                R 88 78 4 5 f2c879 0.9 0.5
                R 97 90 4 5 f2c879 0.95 0.5
                R 88 102 4 5 f2c879 0.3 0.5
                R 62 108 4 5 f2c879 0.85 0.5
                R 70 120 4 5 f2c879 0.4 0.5
                R 118 100 4 5 f2c879 0.9 0.5
                R 132 112 4 5 f2c879 0.8 0.5
                R 6 106 4 5 f2c879 0.7 0.5
                C 41 112 9 f2c879 0.1
                C 99 92 10 f2c879 0.1
                C 120 102 9 f2c879 0.1
                P dbe6f2 0.4 0.9 M14 12 L12 22 M33 40 L31 52 M52 8 L50 18 M64 46 L62 58 M92 14 L90 26 M118 36 L116 48 M136 10 L134 20 M100 58 L98 68 M20 70 L18 80 M130 64 L128 76 M60 84 L58 94 M106 100 L104 112 M44 122 L42 132 M136 126 L134 136 M12 126 L10 134
                C 22 30 1.5 eaf2fa 0.75
                C 44 62 1.9 eaf2fa 0.7
                C 58 32 1.2 eaf2fa 0.7
                C 101 38 1.8 eaf2fa 0.75
                C 126 56 1.4 eaf2fa 0.7
                C 112 20 1.1 eaf2fa 0.6
                C 34 104 1.3 eaf2fa 0.6
                C 92 118 1.7 eaf2fa 0.6
                C 122 88 1.3 eaf2fa 0.6
                P eaf2fa 0.28 1.6 M44 62 C44.6 70 43.4 78 44 90 M101 38 C100.4 46 101.6 50 101 56 M126 56 C126.5 64 125.5 74 126 84
                R 73 0 4 150 171d27 1 0
                R 0 52 150 4 171d27 1 0
                R 0 138 150 12 171d27 1 0
                R 0 138 150 1.4 5b6879 0.8 0
            """),
            Scenery("fire", "焚き火", Tint(0xFF2A1812.toInt(), 0xFF8A4A2A.toInt(), 0xFF5B3420.toInt()), """
                G 0 0 150 100 11121f 2b2430
                C 20 16 0.7 f3ead6 0.9
                C 46 28 0.5 f3ead6 0.6
                C 62 10 0.6 f3ead6 0.8
                C 88 20 0.5 f3ead6 0.7
                C 112 9 0.7 f3ead6 0.9
                C 134 26 0.5 f3ead6 0.6
                C 75 34 0.5 f3ead6 0.5
                P 1a1b26 1 0 M-4 98 L10 48 L24 98 Z M14 98 L31 34 L48 98 Z M40 98 L52 58 L64 98 Z M88 98 L101 52 L114 98 Z M104 98 L122 30 L140 98 Z M130 98 L143 50 L156 98 Z
                G 0 94 150 56 3a2620 1c1311
                C 75 104 52 ff9a4a 0.06
                C 75 104 38 ff9a4a 0.09
                C 75 106 25 ffb060 0.12
                P 8a4c2a 0.6 0 M30 126 C30 119 50 115 75 115 C100 115 120 119 120 126 C120 133 100 137 75 137 C50 137 30 133 30 126 Z
                P d9572a 1 0 M75 56 C80 70 98 80 95 102 C93 116 85 121 75 121 C65 121 56 115 55 102 C54 90 63 86 65 74 C69 78 70 82 70 86 C76 78 77 66 75 56 Z
                P f39a3c 1 0 M76 74 C80 84 90 90 88 104 C87 114 82 119 75 119 C68 119 62 114 62 105 C62 96 69 94 70 86 C73 89 74 92 74 95 C77 88 78 81 76 74 Z
                P fde08a 1 0 M76 92 C78 98 83 101 82 109 C81 115 79 118 75 118 C71 118 68 115 68 110 C68 104 74 101 76 92 Z
                P 4a2d1c 1 7 M50 126 L98 116
                P 6b4329 1 7 M52 116 L100 126
                P 8a5a38 1 1.2 M55 114.5 L82 120
                C 46 128 5 3d3533 1
                C 58 132 5.5 4a4140 1
                C 75 134 6 3d3533 1
                C 92 132 5.5 4a4140 1
                C 104 128 5 3d3533 1
                C 62 48 0.9 ffc46b 0.9
                C 90 58 0.8 ffc46b 0.8
                C 84 38 0.7 ffc46b 0.7
                C 70 26 0.6 ffc46b 0.5
            """),
            Scenery("forest", "朝の森", Tint(0xFF21382A.toInt(), 0xFF4D7355.toInt(), 0xFF3E6B4A.toInt()), """
                G 0 0 150 120 f7efcf bcd8b8
                C 48 40 30 fffbe6 0.35
                C 48 40 22 fffbe6 0.45
                C 48 40 13 fffdf0 1
                P b3cfae 1 0 M0 100 C20 78 38 84 56 76 C78 66 96 82 114 74 C130 68 142 74 150 70 V120 H0 Z
                P 92b892 1 0 M4 112 L16 72 L28 112 Z M24 112 L38 62 L52 112 Z M56 112 L68 74 L80 112 Z M80 112 L95 60 L110 112 Z M108 112 L120 72 L132 112 Z M126 112 L141 64 L156 112 Z
                R -10 98 120 6 ffffff 0.4 3
                P 5f9168 1 0 M-14 128 L6 74 L26 128 Z M36 128 L54 80 L72 128 Z M92 128 L112 70 L132 128 Z M124 128 L146 78 L168 128 Z
                R 40 112 130 7 ffffff 0.32 3.5
                P 3e6b4a 1 0 M0 128 C30 118 56 126 84 122 C110 118 132 124 150 120 V150 H0 Z
                P 2f553a 1 0 M-22 150 L0 84 L22 150 Z M118 150 L142 78 L166 150 Z
                P ffffff 0.16 0 M48 40 L70 150 L96 150 Z M48 40 L16 150 L36 150 Z
                P 2f4f3a 0.8 1 M78 30 C80 27 82 27 83.5 30 C85 27 87 27 89 30 M96 40 C97.5 37.5 99 37.5 100.2 40 C101.4 37.5 103 37.5 104.5 40
                C 60 134 1.2 f6e58a 0.9
                C 72 140 1.2 ffffff 0.9
                C 90 133 1.1 f6e58a 0.9
                C 100 142 1.2 ffffff 0.85
                C 44 142 1.1 ffffff 0.85
            """)
        )
    }
}
