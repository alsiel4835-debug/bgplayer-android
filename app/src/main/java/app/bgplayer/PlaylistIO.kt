package app.bgplayer

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlin.math.abs

/**
 * プレイリストの書き出し・読み込み。
 * 形式は .m3u8（UTF-8 のテキスト）。曲のファイルは入れず、曲の場所と曲名だけを書くので、1件数KBと軽い。
 * 多くの音楽プレーヤーでも読める、一般的な形式。
 */
object PlaylistIO {
    /** プレイリストの絵。ほかのプレーヤーではコメントとして読み飛ばされる */
    private const val PIC = "#BGPLAYER-PIC:"

    fun toM3u(p: Playlist, songs: List<Song>): String {
        val sb = StringBuilder("#EXTM3U\n#PLAYLIST:").append(p.name).append('\n')
        if (p.pic.isNotEmpty()) sb.append(PIC).append(p.pic).append('\n')
        for (s in songs) {
            val name = if (s.artist.isEmpty()) s.title else "${s.artist} - ${s.title}"
            sb.append("#EXTINF:").append(s.durationMs / 1000).append(',').append(name).append('\n')
            sb.append(s.path.ifEmpty { s.fileName }).append('\n')
        }
        return sb.toString()
    }

    private fun safeName(n: String): String {
        val s = n.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().trimStart('.')
        return s.ifEmpty { "playlist" }.take(60)
    }

    /** 選んだフォルダに、プレイリスト1件につき1ファイル書き出す。書けた数を返す */
    fun exportAll(c: Context, tree: Uri, lists: List<Playlist>, songsOf: (Playlist) -> List<Song>): Int {
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        var n = 0
        for (p in lists) {
            try {
                val doc = DocumentsContract.createDocument(c.contentResolver, dir, "application/octet-stream", safeName(p.name) + ".m3u8")
                    ?: continue
                c.contentResolver.openOutputStream(doc)?.use { it.write(toM3u(p, songsOf(p)).toByteArray(Charsets.UTF_8)) } ?: continue
                n++
            } catch (e: Exception) {
                // 書けなかったものは飛ばす
            }
        }
        return n
    }

    class Imported(val name: String, val songs: List<Song>, val missing: Int, val pic: String = "")

    /** .m3u / .m3u8 を読み、端末の曲と照らし合わせる。ファイル名 → 曲名と長さ の順で探す */
    fun read(c: Context, uri: Uri, all: List<Song>): Imported? {
        val text = try {
            c.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return null
        } catch (e: Exception) {
            return null
        }
        val byFile = HashMap<String, Song>()
        for (s in all) if (s.fileName.isNotEmpty()) byFile.putIfAbsent(s.fileName.lowercase(), s)

        var name = displayName(c, uri)?.substringBeforeLast('.') ?: "読み込んだプレイリスト"
        val found = ArrayList<Song>()
        var missing = 0
        var pic = ""
        var info: Pair<Long, String>? = null
        for (raw in text.lines()) {
            val line = raw.trim().removePrefix("\uFEFF")
            when {
                line.isEmpty() -> {}
                line.startsWith("#PLAYLIST:") -> line.removePrefix("#PLAYLIST:").trim().takeIf { it.isNotEmpty() }?.let { name = it }
                line.startsWith(PIC) -> pic = Scenery.of(line.removePrefix(PIC).trim())?.key ?: ""
                line.startsWith("#EXTINF:") -> {
                    val body = line.removePrefix("#EXTINF:")
                    val sec = body.substringBefore(',').trim().toLongOrNull() ?: -1L
                    info = sec to body.substringAfter(',', "").trim()
                }
                line.startsWith("#") -> {}
                else -> {
                    val file = line.substringAfterLast('/').substringAfterLast('\\').lowercase()
                    val s = byFile[file] ?: info?.let { (sec, label) -> byLabel(all, sec, label) }
                    if (s != null) found += s else missing++
                    info = null
                }
            }
        }
        return Imported(name, found, missing, pic)
    }

    private fun byLabel(all: List<Song>, sec: Long, label: String): Song? {
        if (label.isEmpty()) return null
        return all.firstOrNull { s ->
            val l = if (s.artist.isEmpty()) s.title else "${s.artist} - ${s.title}"
            (l == label || s.title == label) && (sec < 0 || abs(s.durationMs / 1000 - sec) <= 2)
        }
    }

    private fun displayName(c: Context, uri: Uri): String? = try {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
