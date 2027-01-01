package app.bgplayer

import android.content.Context
import android.content.SharedPreferences

/** 「楽譜」の絵のつまみ。形・動き・色の3つに分け、それぞれ最初の値が標準 */
object ScoreOpts {
    /** names があれば選択肢（値は番号）、なければ min〜max の数 */
    class Knob(
        val key: String, val label: String, val std: Int,
        val names: List<String> = emptyList(), val notes: List<String> = emptyList(),
        val min: Int = 0, val max: Int = 0, val step: Int = 1, val unit: String = ""
    ) {
        fun get(c: Context): Int {
            val v = sp(c).getInt(at(c), first(c))
            return if (names.isEmpty()) v.coerceIn(min, max) else if (v in names.indices) v else std
        }

        fun set(c: Context, v: Int) = sp(c).edit().putInt(at(c), v).apply()
        /** 保存する場所。「7 楽譜・円の操作」の分は「6 楽譜」と別 */
        fun at(c: Context) = if (orbit(c)) "orbit:$key" else key
        /** まだ何も選んでいないときの値 */
        private fun first(c: Context) = if (orbit(c)) ORBIT[this] ?: std else std
        fun text(v: Int) = if (names.isEmpty()) "$v$unit" else names[v]
    }

    /** いまの再生中の画面が「7 楽譜・円の操作」か */
    fun orbit(c: Context) = (if (Prefs.timerOn(c)) Prefs.comboStyle(c) else Prefs.look(c)) == Looks.ORBIT

    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("score", Context.MODE_PRIVATE)

    val GROUPS = Knob("groups", "グループの数", 3, min = 1, max = 5, unit = "つ")
    val LINES = Knob("lines", "線の数（1グループ）", 26, min = 4, max = 36, unit = "本")
    val SHAPE = Knob("shape", "線の形", 1, listOf("曲にまかせる", "丸い点", "二重の棒", "斜線の棒"))
    val INK = Knob(
        "ink", "線の見た目", 0, listOf("くっきり", "細く淡い", "にじむ光", "筆", "点の列", "砂粒"),
        listOf(
            "はっきりした線。", "細くて、うすい線。", "まわりに光がにじむ、やわらかい線。", "根元が太く、先へ行くほど細くなる。",
            "小さな点が並んで線になる。", "細かい粒が散らばって線になる。根元は濃く、外へ行くほどまばらになる。"
        )
    )
    val BAR = Knob(
        "bar", "縦棒", 0, listOf("見せる", "透明"),
        listOf("音の高さごとの棒が、外へ伸び縮みする。", "棒だけが見えなくなる。つなぎは、見せているときと同じ場所を結ぶ。")
    )
    val FADE = Knob(
        "fade", "外へ行くほど薄く", 0, listOf("しない", "少し", "消えるまで"),
        listOf("線の先まで同じ濃さ。", "先のほうが少し薄くなる。つなぎの線も少し薄くなる。", "内側から出て、先は溶けるように消える。つなぎの線はうっすら残る。")
    )
    val RING = Knob(
        "ring", "円の使い方", 0, listOf("今のまま", "曲の地図", "音量の弧", "数秒の跡", "1本だけ",
            "音名の輪", "まるい五線譜", "惑星の軌道", "形が変わる円", "切れた円がつながる", "傾く円", "年輪", "プレイリストの輪", "音名の縦幅"),
        listOf(
            "グループごとに2本の円。線の土台。",
            "円の1周が曲の長さ。12時から右回りに、そのときの音の強さを刻む。内側が低い音、外側が高い音。一度聴いた所は曲ごとに覚えていて、次は薄く出る。",
            "その高さの音が強いほど、12時から弧が長く伸びる。",
            "10秒で1周しながら、鳴った音を円に残す。古い跡から薄れていく。",
            "グループごとに1本だけ。ふだんは薄く、鳴ると濃く太くなる。",
            "円を12の音（C＝ド から右回り）に分け、鳴っている音が光る。和音ごとに光る形が変わる。内側が低い音域。",
            "円を五線に見立て、メロディーらしい音を音符にして並べる。12時がいまで、左回りに流れていく。歌や楽器が重なると外れることもある。",
            "円ごとに星が1つ。その高さの音が強いほど、速く大きく回る。",
            "円そのものが、音に合わせて外へふくらむ。",
            "静かなときは切れ切れの円。音が満ちると、1本につながる。",
            "円が立体的に傾いて回る。音が強いほど大きく傾く。",
            "その曲を聴くたびに輪が1本増える（30秒以上聴いたら1回）。いちばん外の輪は、聴いている間に伸びていく。",
            "円の1周が、いま流している曲の並び全体。済んだ曲・いまの曲・これからの曲が分かる。",
            "円の1周が12の音。鳴っている音の所だけ、円が上下にふくらんで震える。「縦棒」を透明にすると、広く大きく見える。"
        )
    )
    val FILTER = Knob(
        "filter", "フィルター（線だけにかかる）", 0, listOf("なし", "ぼかす", "遠くに", "すりガラス", "リブガラス"),
        listOf(
            "そのまま。", "全体をやわらかくぼかす。", "外側の輪ほど、ぼやけて薄くなる。奥へ離れていくように見える。",
            "ざらざらしたガラスの向こうにあるように見える。", "縦にすじの入ったガラスの向こうで、線が細かく分かれて見える。"
        )
    )
    val POWER = Knob("power", "フィルターの強さ", 40, min = 0, max = 100, step = 10, unit = "%")
    val PLATE = Knob(
        "plate", "ガラスの板", 0, listOf("見せない", "見せる"),
        listOf("背景は黒のまま。線だけがガラス越しの見た目になる。", "円いガラスの板が、うすく白く光って見える。")
    )
    val LINK = Knob(
        "link", "つなぎ方", 0,
        listOf("曲にまかせる", "となりへ", "となりへ波で", "つながない", "面で囲む", "星形に", "鳴った線どうし", "グループをまたぐ", "円にまとう"),
        listOf(
            "静かな曲は波、激しい曲はまっすぐ。", "外まわりの形が見える。", "外まわりがやわらかく見える。", "1本1本の動きだけを見る。",
            "グループごとの広がりが、面の大きさで見える。", "いくつか先の線とつなぐ。網目のような模様になる。",
            "いま鳴っている線だけを結ぶ。和音や重なりが図形になる。", "内側と外側の線を結ぶ。低い音と高い音の関係が見える。",
            "鳴った音から音へ、円に沿って糸が巻きつく。ジャケットの前は横切らない。"
        )
    )
    val TIE = Knob(
        "tie", "つなぎの濃さ", 1, listOf("いつも同じ", "曲の音量で"),
        listOf("音量に関係なく、はっきり結ぶ。", "大きい音では濃くしっかり、小さい音では細かくほどけて、淡く余韻を残して消える。")
    )
    val REACH = Knob("reach", "伸び方", 100, min = 20, max = 200, step = 10, unit = "%")
    val MOVE = Knob(
        "move", "1本の動き方", 2, listOf("きびきび", "ばね", "ゆったり", "はじく"),
        listOf("さっと伸びて、少し行きすぎて戻る。", "大きく行きすぎて、何度かはずむ。", "ゆっくり伸びて、ゆっくり戻る。", "一瞬で伸びて、すっと戻る。")
    )
    private val ONOFF = listOf("オフ", "オン")
    val CALM = Knob("calm", "静かな曲をおだやかに見せる", 60, min = 0, max = 100, step = 10, unit = "%")
    val SWAY = Knob(
        "sway", "円の大きくなり方", 0, listOf("しない", "音の強さで", "音の高さで", "強さと高さで"),
        listOf(
            "円の大きさは、ほとんど変わらない。", "強く鳴るほど、どの円もそろって中心から外へ大きくなる。",
            "いちばん鳴っている高さの円が大きくなる。内側が低い音、外側が高い音。",
            "円ごとに、その高さの音が強いほど大きくなる。いちばん表情が出る。"
        )
    )
    val SWAY_SIZE = Knob("swaySize", "円の大きくなる幅", 50, min = 10, max = 100, step = 10, unit = "%")
    val TEMPO = Knob(
        "tempo", "テンポに合わせて速く動かす", 0, ONOFF,
        listOf("どの曲も同じ速さで動く。", "音の細かい曲ほど、伸び縮みが速くなる。ゆっくりした曲は変わらない。（「きびきび」「はじく」はもともと速いので、変わらない）")
    )
    val SENSE = Knob(
        "sense", "小さな強弱を大きく見せる", 0, ONOFF,
        listOf("強弱の差が小さい所は、動きも小さい。", "静かな曲や、強弱の差が小さい曲でも、大きく伸び縮みする。にぎやかな曲では動きが増える。")
    )
    val SPREAD = Knob(
        "spread", "まわりへの伝わり方", 0, listOf("伝わらない", "となりも引っぱる", "波紋", "いっせいに"),
        listOf("鳴った線だけが動く。", "鳴った線につられて、両どなりも少し伸びる。", "鳴った所から、輪にそって左右へ広がっていく。", "グループの全部の線が、そろって動く。")
    )
    val TURN = Knob(
        "turn", "回し方", 1, listOf("回さない", "ゆっくり回る", "グループごとに逆", "音の大きさで進む", "ジャケットも"),
        listOf("線の場所は動かない。", "輪全体が右回りに回る。ジャケットはまっすぐのまま。", "となりの輪どうしが反対に回る。", "大きい音で進み、静かな所ではほとんど止まる。", "レコードのように、ジャケットごと回る。")
    )
    val LAP = Knob("lap", "1周の時間", 60, min = 15, max = 180, step = 5, unit = "秒")
    val ROLE = Knob(
        "role", "色で何を伝えるか", 3, listOf("グループ", "音の高さ", "音の強さ", "鳴ってからの時間", "部品", "主役", "曲の進み"),
        listOf(
            "低い音・高い音の輪を見分ける。", "低い音から高い音へ、少しずつ色が変わる。", "小さい音と大きい音で色が変わる。",
            "鳴った瞬間・響いている間・静かなときで色が変わる。", "線・つなぎ・点・輪を塗り分ける。", "いちばん強く鳴っている線だけに色がつく。",
            "時計の12時から右回りに、曲が進んだ所まで色が変わる。"
        )
    )
    val HUE = Knob(
        "hue", "円の色", 0, listOf("線と同じ決まり", "円ごとに固定"),
        listOf("「色で何を伝えるか」に合わせて変わる。", "内側の円から順に「色の数」の色を1つずつ使い、その曲の間は変わらない。円（グループの数）のほうが多いときは、はじめの色に戻る。")
    )
    val PICK = Knob(
        "pick", "ジャケットからの選び方", 0, listOf("占める割合が大きい順", "目立つ色"),
        listOf("面積の大きい色から使う。暗い色は、黒い紙で見えるように明るくする。", "面積は小さくても、鮮やかで目立つ色を使う。")
    )
    val COLORS = Knob("colors", "色の数", 3, min = 1, max = 5, unit = "色")

    val PARTS = listOf(
        "形" to listOf(GROUPS, BAR, LINES, SHAPE, INK, FADE, RING, FILTER, POWER, PLATE, LINK, TIE),
        "動き" to listOf(REACH, CALM, SENSE, MOVE, TEMPO, SPREAD, SWAY, SWAY_SIZE, TURN, LAP),
        "色" to listOf(ROLE, HUE, PICK, COLORS)
    )
    val ALL = PARTS.flatMap { it.second }
    /** 組み合わせを選んでも変えない、独立したつまみ */
    private val LOOKS = ALL - listOf(TEMPO, SENSE, CALM)

    /** いまの組み合わせでは効かないつまみは出さない */
    fun shown(c: Context, k: Knob) = when (k) {
        LAP -> TURN.get(c) != 0
        SWAY_SIZE -> SWAY.get(c) != 0
        TIE -> LINK.get(c) == 6 || LINK.get(c) == 8
        PLATE -> FILTER.get(c) in 3..4
        POWER -> FILTER.get(c) != 0
        COLORS -> HUE.get(c) == 1 || ROLE.get(c) !in listOf(3, 5, 6)
        else -> true
    }

    /** 「7 楽譜・円の操作」の最初の設定（書いていないつまみは標準） */
    private val ORBIT = mapOf(
        LINES to 16, SHAPE to 0, INK to 5, LINK to 6, REACH to 80, SWAY to 3, SWAY_SIZE to 30,
        ROLE to 2, HUE to 1, PICK to 1, COLORS to 4, CALM to 70, SENSE to 1, TEMPO to 1
    )

    /** できあいの組み合わせ（書いていないつまみは標準） */
    val PRESETS: List<Pair<String, Map<Knob, Int>>> = listOf(
        "標準" to emptyMap(),
        "標準2" to mapOf(LINES to 16, LINK to 6, ROLE to 2, PICK to 1, COLORS to 4),
        "標準3" to mapOf(LINES to 16, SHAPE to 0, INK to 5, LINK to 6, REACH to 130, ROLE to 2, PICK to 1, COLORS to 4),
        "標準4" to mapOf(LINES to 16, SHAPE to 0, INK to 5, RING to 5, LINK to 6, REACH to 140, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "標準5" to mapOf(BAR to 1, LINES to 16, SHAPE to 0, INK to 5, LINK to 6, REACH to 130, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "標準6" to mapOf(LINES to 16, SHAPE to 0, INK to 5, FILTER to 3, POWER to 40, LINK to 6, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "標準7" to ORBIT,
        "標準4・棒は透明" to mapOf(LINES to 16, SHAPE to 0, INK to 5, RING to 5, BAR to 1, LINK to 6, REACH to 140, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "縦幅だけ" to mapOf(LINES to 16, SHAPE to 0, INK to 5, RING to 13, BAR to 1, LINK to 3, REACH to 140, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "縦幅と和音" to mapOf(LINES to 16, SHAPE to 0, INK to 5, RING to 13, BAR to 1, LINK to 6, REACH to 140, SWAY to 3, SWAY_SIZE to 50, ROLE to 2, PICK to 1, COLORS to 4),
        "曲の地図" to mapOf(LINES to 16, SHAPE to 0, INK to 5, LINK to 6, REACH to 130, ROLE to 2, PICK to 1, COLORS to 4, RING to 1),
        "広がる円" to mapOf(GROUPS to 4, HUE to 1, LINES to 16, SHAPE to 0, INK to 5, LINK to 6, REACH to 130, ROLE to 2, PICK to 1, COLORS to 4, SWAY to 3),
        "円にまとう" to mapOf(GROUPS to 4, BAR to 1, HUE to 1, LINES to 16, SHAPE to 0, INK to 5, LINK to 8, REACH to 130, ROLE to 2, PICK to 1, COLORS to 4, SWAY to 3),
        "消えていく光" to mapOf(INK to 2, FADE to 2, LINK to 3),
        "砂粒" to mapOf(INK to 5, FADE to 2, LINK to 3, LINES to 32),
        "遠くの光" to mapOf(INK to 2, FILTER to 2, LINK to 1),
        "ガラス越し" to mapOf(FILTER to 4, PLATE to 1, LINK to 3, LINES to 32),
        "和音が図形に" to mapOf(LINK to 6, LINES to 16),
        "水面" to mapOf(LINK to 4, SPREAD to 2, ROLE to 1, LINES to 24),
        "熱" to mapOf(LINK to 4, SPREAD to 1, ROLE to 2, LINES to 22, REACH to 130),
        "主役が光る" to mapOf(LINK to 3, SHAPE to 2, ROLE to 5, MOVE to 0, LINES to 20),
        "進む時計" to mapOf(GROUPS to 2, LINK to 1, ROLE to 6, SPREAD to 1, LINES to 30, TURN to 0),
        "くもの巣" to mapOf(LINK to 7, ROLE to 0, GROUPS to 4, LINES to 18)
    )

    fun apply(c: Context, p: Map<Knob, Int>) {
        val e = sp(c).edit()
        for (k in LOOKS) e.putInt(k.at(c), p[k] ?: k.std)
        e.apply()
    }

    fun isPreset(c: Context, p: Map<Knob, Int>) = LOOKS.all { it.get(c) == (p[it] ?: it.std) }

    fun describe(c: Context) = "【楽譜の設定】\n" + ALL.filter { shown(c, it) }.joinToString("\n") { "${it.label}：${it.text(it.get(c))}" }

    /** 曲の性格（0＝激しい〜1＝静か）。一度調べた曲は覚えておき、次は最初から合った形で出す */
    fun soft(c: Context, title: String): Float = sp(c).getFloat("soft:${title.hashCode()}", -1f)
    /** この曲を聴いた回数（「年輪」） */
    fun plays(c: Context, title: String) = sp(c).getInt("plays:${title.hashCode()}", 0)
    fun addPlay(c: Context, title: String) = sp(c).edit().putInt("plays:${title.hashCode()}", plays(c, title) + 1).apply()
    fun setSoft(c: Context, title: String, v: Float) = sp(c).edit().putFloat("soft:${title.hashCode()}", v).apply()
}
