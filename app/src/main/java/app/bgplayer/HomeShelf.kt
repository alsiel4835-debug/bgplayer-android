package app.bgplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Random

/** ホームの棚1つの設定。look＝見せ方、count＝ホームに出す数、sort＝並び順（アルバムなどのまとまりだけ） */
class Shelf(val kind: String, var on: Boolean, var look: Int, var count: Int, var sort: Int = 0)

/** 棚に並ぶ1枚。group が空なら1曲、そうでなければアルバム・アーティスト・プレイリスト */
class ShelfItem(val title: String, val sub: String, val songs: List<Song>, val group: String = "", val list: Playlist? = null)

/** ホームの棚の種類・設定の保存・中身の選び方 */
object HomeShelf {
    const val BIG = 0
    const val SMALL = 1
    const val ROWS = 2
    const val GRID = 3
    val LOOKS = listOf("大きい絵", "小さい絵", "一覧", "格子")
    val COUNTS = listOf(6, 12, 24)
    val SORTS = listOf("追加が新しい順", "よく聴く順", "名前順")

    /** 種類 → 名前と、空のときの説明 */
    val KINDS = linkedMapOf(
        "recent" to ("最近聴いた曲" to "曲を30秒以上聴くと、ここに並びます。"),
        "lists" to ("プレイリスト" to "「曲」のページでプレイリストを作ると、ここに並びます。"),
        "added" to ("最近追加した曲" to "曲がありません。"),
        "top" to ("よく聴く曲" to "聴いた回数が多い順に、ここに並びます。"),
        "albums" to ("アルバム" to "アルバム名の入った曲がありません。"),
        "artists" to ("アーティスト" to "アーティスト名の入った曲がありません。"),
        "week" to ("今週のおまかせ" to "曲がありません。"),
        "lost" to ("しばらく聴いていない曲" to "最後に聴いてから2週間たった曲が、ここに並びます。"),
        "fresh" to ("まだ聴いていない曲" to "まだ聴いていない曲はありません。")
    )
    fun name(kind: String) = KINDS[kind]?.first ?: ""
    fun grouped(kind: String) = kind == "lists" || kind == "albums" || kind == "artists"

    fun standard() = listOf(
        Shelf("recent", true, BIG, 12), Shelf("lists", true, SMALL, 12), Shelf("added", true, ROWS, 6),
        Shelf("top", true, SMALL, 12), Shelf("albums", true, BIG, 12), Shelf("artists", true, SMALL, 12),
        Shelf("week", true, GRID, 6), Shelf("lost", false, ROWS, 6), Shelf("fresh", false, ROWS, 6)
    )

    fun load(c: Context): MutableList<Shelf> {
        val std = standard()
        val out = mutableListOf<Shelf>()
        try {
            val arr = JSONArray(Prefs.sp(c).getString("homeShelves", null) ?: return std.toMutableList())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val k = o.optString("k")
                if (k !in KINDS || out.any { it.kind == k }) continue
                out += Shelf(k, o.optBoolean("on"), o.optInt("look").coerceIn(0, LOOKS.size - 1),
                    o.optInt("n").let { if (it in COUNTS) it else 12 }, o.optInt("sort").coerceIn(0, SORTS.size - 1))
            }
        } catch (e: Exception) {
            return std.toMutableList()
        }
        // あとの版で増えた種類は、隠した状態で最後に足す
        for (s in std) if (out.none { it.kind == s.kind }) out += s.apply { on = false }
        return out
    }

    fun save(c: Context, l: List<Shelf>) {
        val arr = JSONArray()
        for (s in l) arr.put(JSONObject().put("k", s.kind).put("on", s.on).put("look", s.look).put("n", s.count).put("sort", s.sort))
        Prefs.sp(c).edit().putString("homeShelves", arr.toString()).apply()
    }

    fun reset(c: Context) = Prefs.sp(c).edit().remove("homeShelves").apply()

    /** その棚の中身を、全部（長いものは200まで） */
    fun items(s: Shelf, songs: List<Song>, lists: List<Playlist>, byId: Map<Long, Song>, plays: Map<String, Plays>, now: Long): List<ShelfItem> {
        fun p(x: Song) = plays[PlayLog.key(x.title, x.artist)]
        fun one(l: List<Song>) = l.map { ShelfItem(it.title, it.artist.ifEmpty { "アーティスト不明" }, listOf(it)) }
        fun heard(l: List<Song>) = l.sumOf { p(it)?.count ?: 0 }
        fun sorted(l: List<ShelfItem>): List<ShelfItem> = when (s.sort) {
            0 -> l.sortedByDescending { i -> i.list?.id ?: i.songs.maxOf { it.added } }
            1 -> l.sortedByDescending { heard(it.songs) }
            else -> l.sortedBy { it.title.lowercase() }
        }
        return when (s.kind) {
            "recent" -> one(songs.filter { p(it) != null }.sortedByDescending { p(it)!!.last }.take(200))
            "top" -> one(songs.filter { p(it) != null }.sortedWith(compareByDescending<Song> { p(it)!!.count }.thenByDescending { p(it)!!.last }).take(200))
            "added" -> one(songs.sortedByDescending { it.added }.take(200))
            "lost" -> one(songs.filter { x -> p(x)?.let { now - it.last > 14 * DAY } == true }.sortedBy { p(it)!!.last }.take(200))
            "fresh" -> one(songs.filter { p(it) == null }.sortedByDescending { it.added }.take(200))
            "week" -> one(songs.sortedBy { it.id }.shuffled(Random(week(now))).take(24))
            "lists" -> sorted(lists.map { l -> ShelfItem(l.name, "${l.items.size}曲", l.items.mapNotNull { byId[it.songId] }, "l${l.id}", l) })
            "albums" -> sorted(songs.filter { it.album.isNotEmpty() }.groupBy { it.albumId }.map { (id, l) ->
                val who = l.map { it.artist }.filter { it.isNotEmpty() }.distinct()
                ShelfItem(l[0].album, if (who.size == 1) who[0] else if (who.isEmpty()) "${l.size}曲" else "いろいろなアーティスト",
                    l.sortedWith(compareBy({ it.track }, { it.title })), "a$id")
            })
            "artists" -> sorted(songs.filter { it.artist.isNotEmpty() }.groupBy { it.artist }.map { (a, l) -> ShelfItem(a, "${l.size}曲", l, "p$a") })
            else -> emptyList()
        }
    }

    /** 月曜の始まりで変わる番号。「今週のおまかせ」は、その週の間は同じ並び */
    private fun week(now: Long): Long {
        val t = Calendar.getInstance().apply { timeInMillis = now }
        val day = (now + t.get(Calendar.ZONE_OFFSET) + t.get(Calendar.DST_OFFSET)) / DAY
        return (day + 3) / 7
    }

    private const val DAY = 86_400_000L
}
