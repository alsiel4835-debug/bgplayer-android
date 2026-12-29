package app.bgplayer

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("bgplayer", Context.MODE_PRIVATE)

    fun wallpaper(c: Context): Boolean = sp(c).getBoolean("wallpaper", false)
    fun setWallpaper(c: Context, on: Boolean) = sp(c).edit().putBoolean("wallpaper", on).apply()

    /** 全画面表示（時計・電池・ホームボタンを隠す）。最初からオン */
    fun immersive(c: Context): Boolean = sp(c).getBoolean("immersive", true)
    fun setImmersive(c: Context, on: Boolean) = sp(c).edit().putBoolean("immersive", on).apply()

    /** タイマーを表示する（メニューに出し、再生中画面をタイマーと曲の2つに分ける）。最初はオン */
    fun timerOn(c: Context): Boolean = sp(c).getBoolean("timerOn", true)
    fun setTimerOn(c: Context, on: Boolean) = sp(c).edit().putBoolean("timerOn", on).apply()

    /** タイマー表示オンのときの再生中画面：split（上下に分割）／ring（レコードの二重リング）／cd（ディスクマン）／tape（カセット） */
    fun comboStyle(c: Context): String {
        val v = sp(c).getString("comboStyle", "ring") ?: "ring"
        return if (v == "type") "cd" else v // 「数字」はなくなり、代わりに「CD」
    }
    fun setComboStyle(c: Context, v: String) = sp(c).edit().putString("comboStyle", v).apply()

    /** 分割の画面の本体の色（0＝ブラック、1＝グレー、2＝レッド、3＝ブルー、4＝クリーム） */
    fun bodyColor(c: Context): Int = sp(c).getInt("bodyColor", 0)
    fun setBodyColor(c: Context, v: Int) = sp(c).edit().putInt("bodyColor", v).apply()

    /** 見た目：Looks.RECORD か Looks.JACKET */
    fun look(c: Context): String = sp(c).getString("look", Looks.RECORD) ?: Looks.RECORD
    fun setLook(c: Context, v: String) = sp(c).edit().putString("look", v).apply()

    /** いま流している曲の並び（すべての曲／どのプレイリストか） */
    fun queueName(c: Context): String = sp(c).getString("queueName", "") ?: ""
    fun queueList(c: Context): Long = sp(c).getLong("queueList", -1L)
    /** タイマーが流している曲の並びの目印（"timer:all" など）。手で選んだときは空 */
    fun queueKey(c: Context): String = sp(c).getString("queueKey", "") ?: ""
    fun setQueue(c: Context, name: String, listId: Long, key: String = "") =
        sp(c).edit().putString("queueName", name).putLong("queueList", listId).putString("queueKey", key).apply()
}
