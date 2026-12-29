package app.bgplayer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.database.ContentObserver
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Player

class MainActivity : ControllerActivity() {
    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private lateinit var playBtn: Button
    private lateinit var shufBtn: Button
    private lateinit var repBtn: Button
    private lateinit var wall: CheckBox
    private lateinit var count: TextView
    private lateinit var list: ListView

    private var songs: List<Song> = emptyList()
    private var dragging = false
    private var observing = false
    private val main = Handler(Looper.getMainLooper())
    private val reloadTask = Runnable { load() }

    // 「Music」フォルダに曲が追加・削除されたら自動で読み込み直す
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(reloadTask)
            main.postDelayed(reloadTask, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        askPermissions()
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 18f
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(16), dp(20), dp(16), dp(8))
        }
        root.addView(text(26f, ACCENT, true).apply { text = "BGプレーヤー" })

        nowTitle = text(20f, INK, true).apply { text = "曲を選んでください"; setPadding(0, dp(14), 0, 0) }
        nowArtist = text(15f, MUTE)
        root.addView(nowTitle)
        root.addView(nowArtist)

        seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val c = controller ?: return
                    if (fromUser && c.duration > 0) time.text = "${fmt(c.duration * p / 1000)} / ${fmt(c.duration)}"
                }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) {
                    dragging = false
                    val c = controller ?: return
                    if (c.duration > 0) c.seekTo(c.duration * s.progress / 1000)
                }
            })
        }
        root.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        time = text(13f, MUTE).apply { text = "0:00 / 0:00" }
        root.addView(time)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        shufBtn = button("シャッフル") { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
        val prev = button("⏮") { controller?.seekToPrevious() }
        playBtn = button("▶") { togglePlay() }
        val next = button("⏭") { controller?.seekToNext() }
        repBtn = button("リピート") {
            controller?.let {
                it.repeatMode = when (it.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
        }
        shufBtn.textSize = 13f
        repBtn.textSize = 13f
        for (b in listOf(shufBtn, prev, playBtn, next, repBtn)) {
            row.addView(b, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        root.addView(row)

        wall = CheckBox(this).apply {
            text = "再生中の曲のジャケットを、ロック画面の壁紙にする"
            setTextColor(INK)
            buttonTintList = ColorStateList.valueOf(ACCENT)
            isChecked = Prefs.wallpaper(this@MainActivity)
            setOnCheckedChangeListener { _, on ->
                Prefs.setWallpaper(this@MainActivity, on)
                if (on) controller?.mediaMetadata?.let { WallpaperHelper.apply(this@MainActivity, it, force = true) }
            }
        }
        root.addView(wall, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        root.addView(button("ロック画面用の操作画面を開く") {
            startActivity(Intent(this, LockPlayerActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        count = text(13f, MUTE).apply { setPadding(0, dp(10), 0, dp(6)) }
        root.addView(count)

        list = ListView(this).apply {
            divider = null
            setOnItemClickListener { _, _, pos, _ -> playFrom(pos) }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun readPermission() =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun askPermissions() {
        val need = mutableListOf(readPermission())
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startLibrary() else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startLibrary()
    }

    private fun startLibrary() {
        if (checkSelfPermission(readPermission()) != PackageManager.PERMISSION_GRANTED) {
            count.text = "曲を読み込むには、音楽へのアクセスを許可してください（設定 → アプリ → BGプレーヤー → 権限）"
            return
        }
        if (!observing) {
            contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            observing = true
        }
        load()
    }

    private fun load() {
        Thread {
            val s = MusicLibrary.load(this)
            runOnUiThread {
                songs = s
                list.adapter = SongAdapter(this, s)
                count.text = if (s.isEmpty()) "「Music」フォルダに曲を入れると、ここに自動で表示されます"
                else "${s.size}曲（Musicフォルダなどから自動で読み込み）"
            }
        }.start()
    }

    private fun playFrom(index: Int) {
        val c = controller ?: return
        c.setMediaItems(songs.map { it.toMediaItem() }, index, 0L)
        c.prepare()
        c.play()
    }

    override fun refresh() {
        val c = controller
        val m = c?.mediaMetadata
        nowTitle.text = m?.title ?: "曲を選んでください"
        nowArtist.text = m?.artist ?: ""
        playBtn.text = if (c?.isPlaying == true) "❚❚" else "▶"
        shufBtn.alpha = if (c?.shuffleModeEnabled == true) 1f else 0.5f
        repBtn.text = when (c?.repeatMode) {
            Player.REPEAT_MODE_ONE -> "1曲"
            Player.REPEAT_MODE_ALL -> "全曲"
            else -> "リピート"
        }
        repBtn.alpha = if (c == null || c.repeatMode == Player.REPEAT_MODE_OFF) 0.5f else 1f
        onTick()
    }

    override fun onTick() {
        val c = controller ?: return
        if (!dragging) {
            seek.progress = if (c.duration > 0) (c.currentPosition * 1000 / c.duration).toInt() else 0
            time.text = "${fmt(c.currentPosition)} / ${fmt(c.duration)}"
        }
    }

    override fun onDestroy() {
        if (observing) contentResolver.unregisterContentObserver(observer)
        main.removeCallbacks(reloadTask)
        super.onDestroy()
    }

    private class SongAdapter(context: Context, items: List<Song>) :
        ArrayAdapter<Song>(context, android.R.layout.simple_list_item_2, android.R.id.text1, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = super.getView(position, convertView, parent)
            val s = getItem(position)
            v.findViewById<TextView>(android.R.id.text1).apply { text = s?.title ?: ""; setTextColor(ControllerActivity.INK) }
            v.findViewById<TextView>(android.R.id.text2).apply { text = s?.artist ?: ""; setTextColor(ControllerActivity.MUTE) }
            return v
        }
    }
}
