package app.bgplayer

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("bgplayer", Context.MODE_PRIVATE)
    fun wallpaper(c: Context): Boolean = sp(c).getBoolean("wallpaper", false)
    fun setWallpaper(c: Context, on: Boolean) = sp(c).edit().putBoolean("wallpaper", on).apply()
}
