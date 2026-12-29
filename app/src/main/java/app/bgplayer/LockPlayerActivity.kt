package app.bgplayer

import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ロックを解除しなくても表示・操作できる、大きなボタンの再生画面。
 * 通知（ロック画面の通知も含む）をタップすると開く。
 */
class LockPlayerActivity : ControllerActivity() {
    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var time: TextView
    private lateinit var play: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(ACCENT)
        }
        root.addView(art, LinearLayout.LayoutParams(dp(280), dp(280)))

        title = TextView(this).apply {
            textSize = 24f
            setTextColor(INK)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(4))
        }
        artist = TextView(this).apply { textSize = 16f; setTextColor(MUTE); gravity = Gravity.CENTER }
        time = TextView(this).apply { textSize = 14f; setTextColor(MUTE); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(artist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(time, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(24), 0, dp(24)) }
        fun big(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            textSize = 30f
            setOnClickListener { onClick() }
        }
        val prev = big("⏮") { controller?.seekToPrevious() }
        play = big("▶") { togglePlay() }
        val next = big("⏭") { controller?.seekToNext() }
        for (b in listOf(prev, play, next)) row.addView(b, LinearLayout.LayoutParams(dp(96), dp(96)).apply { marginStart = dp(6); marginEnd = dp(6) })
        root.addView(row)

        root.addView(Button(this).apply {
            text = "閉じる"
            textSize = 16f
            isAllCaps = false
            setOnClickListener { finish() }
        })
        root.addView(TextView(this).apply {
            text = "この画面は、ロックを解除しなくても操作できます"
            textSize = 13f
            setTextColor(MUTE)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        setContentView(root)
        applyImmersive(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive(this)
    }

    override fun refresh() {
        val c = controller
        val m = c?.mediaMetadata
        title.text = m?.title ?: "再生中の曲はありません"
        artist.text = m?.artist ?: ""
        play.text = if (c?.isPlaying == true) "❚❚" else "▶"
        art.setImageBitmap(artwork())
        onTick()
    }

    override fun onTick() {
        val c = controller ?: return
        time.text = "${fmt(c.currentPosition)} / ${fmt(c.duration)}"
    }
}
