package app.bgplayer

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("bgplayer", Context.MODE_PRIVATE)

    fun wallpaper(c: Context): Boolean = sp(c).getBoolean("wallpaper", false)
    fun setWallpaper(c: Context, on: Boolean) = sp(c).edit().putBoolean("wallpaper", on).apply()

    /** 画面を消すたびに、ロック画面の上に分割の再生中画面を出しておく */
    fun lockAuto(c: Context): Boolean = sp(c).getBoolean("lockAuto", false)
    fun setLockAuto(c: Context, on: Boolean) = sp(c).edit().putBoolean("lockAuto", on).apply()

    /** 全画面表示（時計・電池・ホームボタンを隠す）。最初からオン */
    fun immersive(c: Context): Boolean = sp(c).getBoolean("immersive", true)
    fun setImmersive(c: Context, on: Boolean) = sp(c).edit().putBoolean("immersive", on).apply()

    /** スマホの画面の向きがロックされていても、このアプリだけは持つ向きに合わせて回転する。最初はオフ */
    fun freeRotate(c: Context): Boolean = sp(c).getBoolean("freeRotate", false)
    fun setFreeRotate(c: Context, on: Boolean) = sp(c).edit().putBoolean("freeRotate", on).apply()

    /** 画面を消さない：off（いつもどおり消える）／always（開いている間ずっと）／charging（充電中だけ）／timer（タイマーが動いている間だけ） */
    fun keepOn(c: Context): String = sp(c).getString("keepOn", "off") ?: "off"
    fun setKeepOn(c: Context, v: String) = sp(c).edit().putString("keepOn", v).apply()

    /** アプリを開いている間の画面の明るさ（-1＝端末の設定のまま、5〜100＝その明るさ％） */
    fun brightness(c: Context): Int = sp(c).getInt("brightness", -1)
    fun setBrightness(c: Context, v: Int) = sp(c).edit().putInt("brightness", v).apply()

    /** シークバーの下に、今の位置と曲の長さ（秒数）を出す。最初はオン */
    fun seekTimes(c: Context): Boolean = sp(c).getBoolean("seekTimes", true)
    fun setSeekTimes(c: Context, on: Boolean) = sp(c).edit().putBoolean("seekTimes", on).apply()

    /** 正方形でないジャケットを整える（余白は切り、横長の絵はまわりをぼかして正方形に）。最初はオン */
    fun fitJacket(c: Context): Boolean = sp(c).getBoolean("fitJacket", true)
    fun setFitJacket(c: Context, on: Boolean) = sp(c).edit().putBoolean("fitJacket", on).apply()

    /** メニューに「ホーム」（曲の棚）を出す。最初はオン */
    fun homeTab(c: Context): Boolean = sp(c).getBoolean("homeTab", true)
    fun setHomeTab(c: Context, on: Boolean) = sp(c).edit().putBoolean("homeTab", on).apply()

    /** 「ホーム」の背景に、いまの曲のジャケットをぼかして敷く。最初はオン */
    fun homeBlur(c: Context): Boolean = sp(c).getBoolean("homeBlur", true)
    fun setHomeBlur(c: Context, on: Boolean) = sp(c).edit().putBoolean("homeBlur", on).apply()

    /** タイマーを表示する（メニューに出し、再生中画面をタイマーと曲の2つに分ける）。最初はオン */
    fun timerOn(c: Context): Boolean = sp(c).getBoolean("timerOn", true)
    fun setTimerOn(c: Context, on: Boolean) = sp(c).edit().putBoolean("timerOn", on).apply()

    /** タイマー表示オンのときの再生中画面：split（上下に分割）／ring（レコードの二重リング）／cd（ディスクマン）／tape（カセット）／score（円い楽譜） */
    fun comboStyle(c: Context): String {
        val v = sp(c).getString("comboStyle", "ring") ?: "ring"
        return if (v == "type") "cd" else v // 「数字」はなくなり、代わりに「CD」
    }
    fun setComboStyle(c: Context, v: String) = sp(c).edit().putString("comboStyle", v).apply()

    /** 分割の画面の本体の色（-1＝ジャケットに合わせる、0＝ブラック、1＝グレー、2＝レッド、3＝ブルー、4＝クリーム、5＝ホワイト、6＝真っ黒） */
    fun bodyColor(c: Context): Int = sp(c).getInt("bodyColor2", -1)
    fun setBodyColor(c: Context, v: Int) = sp(c).edit().putInt("bodyColor2", v).apply()

    /** タイマーの色（作業中・休憩中）。Looks の PHASE_COLORS の番号 */
    fun workColor(c: Context): Int = sp(c).getInt("workColor", 0)
    fun breakColor(c: Context): Int = sp(c).getInt("breakColor", 1)
    fun setWorkColor(c: Context, v: Int) = sp(c).edit().putInt("workColor", v).apply()
    fun setBreakColor(c: Context, v: Int) = sp(c).edit().putInt("breakColor", v).apply()

    /** 見た目：Looks の RECORD・JACKET・MIX・OVER・SCORE */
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
