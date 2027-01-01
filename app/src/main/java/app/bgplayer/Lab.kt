package app.bgplayer

import android.content.Context

/**
 * 設定の「開発用」で切り替える、まだ決めきっていない決まりごと。
 * それぞれの最初の選択肢が今の標準。どれにするか決まったら、標準を書き換えてここから消す。
 */
object Lab {
    class Option(val value: String, val label: String, val note: String)

    class Choice(val key: String, val title: String, val question: String, val options: List<Option>) {
        fun get(c: Context): String {
            val v = Prefs.sp(c).getString(key, null)
            return if (options.any { it.value == v }) v!! else options[0].value
        }

        fun set(c: Context, v: String) = Prefs.sp(c).edit().putString(key, v).apply()
        fun changed(c: Context) = get(c) != options[0].value
        fun label(c: Context) = options.first { it.value == get(c) }.label
    }

    val PIC = Choice(
        "labPic", "絵を決める層", "風景の絵を、何に付ける？", listOf(
            Option("list", "プレイリストごと", "プレイリストの画面で選ぶ。流すプレイリストが変わると、絵も変わる"),
            Option("all", "全体で1つ", "何を流していても同じ絵。曲やタイマーとは独立"),
            Option("phase", "作業・休憩ごと", "タイマーの段階で絵が変わる。流す曲とは独立")
        )
    )
    val COLOR = Choice(
        "labColor", "板の色の勝つ順番", "分割の板の色は、どれを優先する？", listOf(
            Option("pic", "風景が優先", "風景の色 → 設定で選んだ色 → ジャケットの色"),
            Option("pick", "選んだ色が優先", "設定で選んだ色 → 風景の色 → ジャケットの色"),
            Option("jacket", "いつもジャケット", "風景を出していても、流れている曲のジャケットの色")
        )
    )
    val LINK = Choice(
        "labLink", "タイマーと曲の連動", "再生ボタンで、何が動く？", listOf(
            Option("together", "いっしょに動く", "再生ボタンや絵のタップで、タイマーと曲が同時に動く。作業と休憩で曲も切り替わる"),
            Option("separate", "別々に動く", "再生ボタンと絵は曲だけ。残り時間のタップでタイマーだけが動く（長押しでタイマー画面）。タイマーは曲に触らない")
        )
    )
    /** 楽譜の画面の背景と操作（ScoreSkin.kt）。選択肢が多いので、開発用の一覧には出さず、再生中の画面を見ながら送って選ぶ */
    val SKIN = Choice(
        "labSkin", "楽譜の背景と操作", "楽譜のまわりを、どう見せる？", listOf(
            Option(Skins.NONE, "今のまま", ""),
            Option(Skins.GRAIN, "粒の紙", ""),
            Option(Skins.GLOW, "ジャケットの余光", ""),
            Option(Skins.DUNES, "砂の地平", ""),
            Option(Skins.ARC, "円に集まる操作", ""),
            Option(Skins.PAPER, "白い紙に墨", ""),
            Option(Skins.GLASS, "すりガラスの操作盤", ""),
            Option(Skins.HUSH, "消える操作盤", ""),
            Option(Skins.BIG, "はみ出す大きな円", "")
        )
    )
    val ALL = listOf(PIC, COLOR, LINK)
    private val EVERY = ALL + SKIN

    private const val PIC_ALL = "labPicAll"
    private const val PIC_WORK = "labPicWork"
    private const val PIC_BREAK = "labPicBreak"

    /** 絵の置き場所（「全体で1つ」は1か所、「作業・休憩ごと」は2か所）。名前と保存先 */
    fun picSlots(c: Context): List<Pair<String, String>> = when (PIC.get(c)) {
        "all" -> listOf("いつも出す絵" to PIC_ALL)
        "phase" -> listOf("作業中の絵" to PIC_WORK, "休憩中の絵" to PIC_BREAK)
        else -> emptyList()
    }

    fun slot(c: Context, slot: String): String = Prefs.sp(c).getString(slot, "") ?: ""
    fun setSlot(c: Context, slot: String, v: String) = Prefs.sp(c).edit().putString(slot, v).apply()

    /** いま出す絵の key。空なら曲のジャケット。listPic は流しているプレイリストに付いている絵 */
    fun picKey(c: Context, listPic: () -> String?): String? = when (PIC.get(c)) {
        "all" -> slot(c, PIC_ALL)
        "phase" -> {
            Pomodoro.load(c)
            slot(c, if (Pomodoro.phase == Pomodoro.Phase.WORK) PIC_WORK else PIC_BREAK)
        }
        else -> listPic()
    }

    fun separate(c: Context) = LINK.get(c) == "separate"

    fun changedCount(c: Context) = EVERY.count { it.changed(c) }

    /** いまの組み合わせでの、上流から下流への流れ */
    fun flow(c: Context): String {
        val music = !separate(c)
        return when (PIC.get(c)) {
            "all" -> if (music) "タイマー → プレイリスト\n絵（独立）" else "タイマー（独立）\nプレイリスト（独立）\n絵（独立）"
            "phase" -> if (music) "タイマー → プレイリスト\nタイマー → 絵" else "タイマー → 絵\nプレイリスト（独立）"
            else -> if (music) "タイマー → プレイリスト → 絵" else "タイマー（独立）\nプレイリスト → 絵"
        }
    }

    fun reset(c: Context) {
        val e = Prefs.sp(c).edit()
        for (x in EVERY) e.remove(x.key)
        for (k in listOf(PIC_ALL, PIC_WORK, PIC_BREAK)) e.remove(k)
        e.apply()
    }
}
