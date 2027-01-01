package app.bgplayer

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

/** 見た目ごとの色 */
class Colors(
    val bg: Int,
    val surface: Int,
    val ink: Int,
    val mute: Int,
    val accent: Int,
    val onAccent: Int,
    val line: Int,
    val track: Int,
    val tabOff: Int,
    val jacket: Boolean
)

object Looks {
    const val RECORD = "record"
    const val JACKET = "jacket"
    const val MIX = "mix"
    const val OVER = "over"
    const val SCORE = "score"
    /** 7 楽譜・円の操作：ボタンも円に沿って並ぶ楽譜。つまみは 6 とは別に覚える */
    const val ORBIT = "orbit"

    /** 1 レコード：黒い盤とオレンジのラベル */
    val record = Colors(
        bg = 0xFF17161A.toInt(),
        surface = 0xFF24222A.toInt(),
        ink = 0xFFF2EFE9.toInt(),
        mute = 0xFFA8A2AD.toInt(),
        accent = 0xFFFF4F2E.toInt(),
        onAccent = 0xFF17161A.toInt(),
        line = 0xFF2F2B34.toInt(),
        track = 0xFF3A3640.toInt(),
        tabOff = 0xFF8A848F.toInt(),
        jacket = false
    )

    /** 6 楽譜：黒い紙と細い線（ScoreView） */
    val score = Colors(
        bg = 0xFF232121.toInt(),
        surface = 0xFF312E2D.toInt(),
        ink = 0xFFF3F0E8.toInt(),
        mute = 0xFFB3ADA5.toInt(),
        accent = 0xFFE9B85A.toInt(),
        onAccent = 0xFF232121.toInt(),
        line = 0xFF3D3937.toInt(),
        track = 0xFF4A4542.toInt(),
        tabOff = 0xFF9A948C.toInt(),
        jacket = false
    )

    /** 4 ジャケット色：背景がジャケットの色に染まる */
    val jacket = Colors(
        bg = 0xFF1B2F4D.toInt(),
        surface = 0x47000000,
        ink = 0xFFFFFFFF.toInt(),
        mute = 0xD9FFFFFF.toInt(),
        accent = 0xFFFFFFFF.toInt(),
        onAccent = 0xFF17181F.toInt(),
        line = 0x26FFFFFF,
        track = 0x40FFFFFF,
        tabOff = 0xD1FFFFFF.toInt(),
        jacket = true
    )
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.px(dp: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics).roundToInt()

fun Context.pxf(dp: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun roundRect(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0, dash: Float = 0f, gap: Float = 0f) =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
        if (stroke > 0) setStroke(stroke, strokeColor, dash, gap)
    }

fun oval(color: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

/** 押したときに波紋が出る背景 */
fun pressable(bg: Drawable?, radius: Float): Drawable =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, roundRect(Color.WHITE, radius))

fun pressableOval(bg: Drawable?): Drawable =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, oval(Color.WHITE))

fun roundOutline(r: Float) = object : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        outline.setRoundRect(0, 0, view.width, view.height, r)
    }
}

val ovalOutline = object : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        outline.setOval(0, 0, view.width, view.height)
    }
}

fun fmtMs(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun minutesText(ms: Long): String = "${(ms + 30_000) / 60_000}分"

/** 上の時計・電池（ステータスバー）と下のホームボタン（ナビゲーションバー）を隠す。端からスワイプすると一時的に出る */
fun applyImmersive(a: Activity) {
    val c = WindowCompat.getInsetsController(a.window, a.window.decorView)
    if (Prefs.immersive(a)) {
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        c.show(WindowInsetsCompat.Type.systemBars())
    }
}
