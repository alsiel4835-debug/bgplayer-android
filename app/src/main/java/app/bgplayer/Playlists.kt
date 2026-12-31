package app.bgplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * プレイリストの1曲分の「目印」。曲のファイルはコピーしない。
 * songId は端末が曲に付けている番号。key は「曲名|アーティスト|秒数」で、
 * PCから曲を入れ直して番号が変わったときに、同じ曲を探し直すために使う。
 */
class Entry(var songId: Long, val key: String)

/** pic は、このプレイリストを流している間に出す絵（Scenery の key）。空なら曲のジャケット */
class Playlist(val id: Long, var name: String, val items: MutableList<Entry>, var pic: String = "")

object PlaylistStore {
    private const val KEY = "playlists"

    fun load(c: Context): MutableList<Playlist> {
        val out = mutableListOf<Playlist>()
        val raw = Prefs.sp(c).getString(KEY, null) ?: return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val items = mutableListOf<Entry>()
                val ja = o.optJSONArray("items") ?: JSONArray()
                for (j in 0 until ja.length()) {
                    val e = ja.getJSONObject(j)
                    items += Entry(e.optLong("s", -1L), e.optString("k", ""))
                }
                out += Playlist(o.getLong("id"), o.optString("name", "プレイリスト"), items, o.optString("pic", ""))
            }
        } catch (e: Exception) {
            // 壊れていたら空から始める
        }
        return out
    }

    fun save(c: Context, lists: List<Playlist>) {
        val arr = JSONArray()
        for (p in lists) {
            val ja = JSONArray()
            for (e in p.items) ja.put(JSONObject().put("s", e.songId).put("k", e.key))
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("pic", p.pic).put("items", ja))
        }
        Prefs.sp(c).edit().putString(KEY, arr.toString()).apply()
    }

    fun nextId(lists: List<Playlist>): Long = (lists.maxOfOrNull { it.id } ?: 0L) + 1L

    /** 番号で見つからない曲を、曲名・アーティスト・長さで探し直す。つなぎ直したら true */
    fun relink(p: Playlist, byId: Map<Long, Song>, byKey: Map<String, Song>): Boolean {
        var changed = false
        for (e in p.items) {
            if (byId.containsKey(e.songId)) continue
            val s = byKey[e.key] ?: continue
            e.songId = s.id
            changed = true
        }
        return changed
    }
}
