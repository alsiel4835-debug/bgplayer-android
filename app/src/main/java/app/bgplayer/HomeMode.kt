package app.bgplayer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * BGプレーヤーを、スマホのホーム画面として使うための切り替え。
 * ホームとしての入口（.HomeEntry）はふだん無効にしてあり、設定でオンにしたときだけ有効にする。
 * オフにすると入口ごと消えるので、必ず元のホームアプリに戻る。
 */
object HomeMode {
    private fun entry(c: Context) = ComponentName(c.packageName, "app.bgplayer.HomeEntry")

    fun enabled(c: Context): Boolean =
        c.packageManager.getComponentEnabledSetting(entry(c)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun set(c: Context, on: Boolean) = c.packageManager.setComponentEnabledSetting(
        entry(c),
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP
    )

    /** いま実際にホームアプリとして選ばれているか */
    fun isDefault(c: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val r = c.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == c.packageName
    }

    /** ほかのアプリの名前と、開くための Intent（名前順） */
    fun apps(c: Context): List<Pair<String, Intent>> {
        val pm = c.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != c.packageName }
            .map { r ->
                r.loadLabel(pm).toString() to Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(r.activityInfo.packageName, r.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            .sortedBy { it.first.lowercase() }
    }
}
