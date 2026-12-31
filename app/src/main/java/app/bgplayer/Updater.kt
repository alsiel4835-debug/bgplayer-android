package app.bgplayer

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * アプリの更新。GitHub の Releases に置いてある最新版と、いま入っている版を比べて、
 * 新しければダウンロードしてインストール画面を開く。
 * 版の番号は GitHub でビルドした回数（version.txt に書いてある）。
 */
object Updater {
    private const val BASE = "https://github.com/alsiel4835-debug/bgplayer-android/releases/download/latest/"

    fun installedVersion(c: Context): Long = try {
        PackageInfoCompat.getLongVersionCode(c.packageManager.getPackageInfo(c.packageName, 0))
    } catch (e: Exception) {
        0L
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            useCaches = false
        }

    /** 公開されている最新版の番号。調べられなければ null */
    fun latestVersion(): Long? = try {
        val conn = open(BASE + "version.txt?t=" + System.currentTimeMillis())
        try {
            if (conn.responseCode != 200) null
            else conn.inputStream.bufferedReader().use { it.readText() }.trim().toLongOrNull()
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    /** 公開されている最新版の変更メモ（CHANGELOG.md）。取れなければ null */
    fun latestNotes(): String? = try {
        val conn = open(BASE + "CHANGELOG.md?t=" + System.currentTimeMillis())
        try {
            if (conn.responseCode != 200) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    /** このアプリに入っている変更メモ */
    fun bundledNotes(c: Context): String? = try {
        c.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }

    // 1行の形：- **版46**　変更点 ／ - **版38**（保存版）　変更点 ／ - **版11〜13**　変更点
    private val noteLine = Regex("^- \\*\\*版(\\d+)(?:〜(\\d+))?\\*\\*(（[^）]*）)?[\\s　]*(.*)$")

    /** 変更メモから、from より新しく to までの版だけを取り出して読みやすくする。なければ空 */
    fun notesBetween(md: String, from: Long, to: Long): String = md.lines().mapNotNull { line ->
        val m = noteLine.find(line.trim()) ?: return@mapNotNull null
        val first = m.groupValues[1].toLong()
        val last = m.groupValues[2].toLongOrNull() ?: first
        if (last > from && first <= to) pretty(m) else null
    }.joinToString("\n\n")

    /** 変更メモ全体を、日付の見出しつきで読みやすくする */
    fun allNotes(md: String): String = md.lines().mapNotNull { line ->
        val m = noteLine.find(line.trim())
        when {
            m != null -> pretty(m)
            line.startsWith("## ") -> "── ${line.removePrefix("## ").trim()} ──"
            else -> null
        }
    }.joinToString("\n\n")

    private fun pretty(m: MatchResult): String {
        val (first, last, mark, text) = m.destructured
        return "版$first${if (last.isEmpty()) "" else "〜$last"}$mark\n$text"
    }

    /** 最新版の APK をアプリ専用の一時フォルダにダウンロードする。progress は 0〜100（大きさ不明なら -1） */
    fun download(c: Context, progress: (Int) -> Unit): File? {
        val dir = File(c.cacheDir, "update").apply { mkdirs() }
        val out = File(dir, "BgPlayer.apk")
        val tmp = File(dir, "BgPlayer.apk.part")
        return try {
            val conn = open(BASE + "BgPlayer.apk")
            try {
                if (conn.responseCode != 200) return null
                val total = conn.contentLengthLong
                var done = 0L
                var last = -2
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            val p = if (total > 0) (done * 100 / total).toInt() else -1
                            if (p != last) {
                                last = p
                                progress(p)
                            }
                        }
                    }
                }
                if (total > 0 && done != total) return null
            } finally {
                conn.disconnect()
            }
            out.delete()
            if (tmp.renameTo(out)) out else null
        } catch (e: Exception) {
            tmp.delete()
            null
        }
    }

    /** ダウンロードした APK のインストール画面を開く */
    fun install(a: Activity, f: File) {
        val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(i)
    }
}
