package app.bgplayer

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.Player

class MainActivity : ControllerActivity() {
    private enum class Tab(val label: String, val icon: Icon) {
        NOW("再生中", Icon.NOTE), SONGS("曲", Icon.LIST), LISTS("プレイリスト", Icon.PLAYLIST), SETTINGS("設定", Icon.GEAR)
    }

    private enum class LS { HOME, DETAIL, PICK }

    private lateinit var ui: Colors
    private lateinit var body: FrameLayout
    private lateinit var miniBox: LinearLayout
    private lateinit var miniArt: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniPlay: ImageView
    private lateinit var miniBar: ProgressBar
    private val tabItems = ArrayList<Triple<Tab, ImageView, TextView>>()
    private var glow: GlowView? = null
    private lateinit var tabBar: LinearLayout
    private var handle: ImageView? = null
    private var land = false
    private var over = false // 5 ジャケット＋パネル（ぼかしたジャケットの背景、ジャケットの手前に半透明の操作パネル）
    private var overBg: ImageView? = null
    private var mix = false // 1+4 ミックス（ジャケット色の背景＋ジャケットの後ろで回る半透明のレコード）
    private val hideBar = Runnable { setBarShown(false) }

    private var tab = Tab.NOW
    private var ls = LS.HOME
    private var curListId = -1L
    private val picks = LinkedHashSet<Long>()
    private var query = ""
    private var delArmed = false

    private var songs: List<Song> = emptyList()
    private var byId: Map<Long, Song> = emptyMap()
    private var byKey: Map<String, Song> = emptyMap()
    private var lists: MutableList<Playlist> = mutableListOf()
    private var libraryMessage = "曲を読み込んでいます…"

    // 再生中タブの部品
    private var turntable: TurntableView? = null
    private var jacketArt: ImageView? = null
    private var nowTitle: TextView? = null
    private var nowArtist: TextView? = null
    private var nowPos: TextView? = null
    private var nowChip: TextView? = null
    private var seek: SeekBar? = null
    private var tCur: TextView? = null
    private var tDur: TextView? = null
    private var playBtn: ImageView? = null
    private var shufBtn: ImageView? = null
    private var repBtn: ImageView? = null
    private var nextRow: View? = null
    private var nextTitle: TextView? = null
    private var nextLen: TextView? = null
    private var dragging = false

    // 一覧タブの部品
    private var listAdapter: BaseAdapter? = null
    private var pickConfirm: TextView? = null
    private var delBtn: TextView? = null
    private var detailEntries: List<Pair<Entry, Song>> = emptyList()

    private var lastMediaId: String? = null
    private var shownPlaying: Boolean? = null
    private var miniPlaying: Boolean? = null
    private var artKey = Int.MIN_VALUE
    private var art: Bitmap? = null
    private var artSeed = ""

    private val main = Handler(Looper.getMainLooper())
    private val reloadTask = Runnable { load() }
    private val disarm = Runnable {
        delArmed = false
        delBtn?.let { styleDelete(it) }
    }
    private var observing = false
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(reloadTask)
            main.postDelayed(reloadTask, 1500)
        }
    }

    // ───────────────────────── 起動と全体の枠

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val look = Prefs.look(this)
        mix = look == Looks.MIX
        over = look == Looks.OVER
        ui = if (look == Looks.JACKET || mix || over) Looks.jacket else Looks.record
        savedInstanceState?.let { s ->
            tab = Tab.values().firstOrNull { it.name == s.getString("tab") } ?: Tab.NOW
            ls = LS.values().firstOrNull { it.name == s.getString("ls") } ?: LS.HOME
            curListId = s.getLong("list", -1L)
            query = s.getString("q", "") ?: ""
        }
        lists = PlaylistStore.load(this)
        land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        buildShell()
        showTab(tab)
        askPermissions()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
        outState.putString("ls", ls.name)
        outState.putLong("list", curListId)
        outState.putString("q", query)
    }

    override fun onStart() {
        super.onStart()
        turntable?.active = true
    }

    override fun onStop() {
        turntable?.active = false
        super.onStop()
    }

    private fun buildShell() {
        val root = FrameLayout(this)
        if (ui.jacket) {
            val g = GlowView(this)
            glow = g
            root.addView(g, FrameLayout.LayoutParams(MATCH, MATCH))
            setBars(g.bgNow())
        } else {
            root.setBackgroundColor(ui.bg)
            setBars(ui.bg)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body = FrameLayout(this)
        col.addView(body, lin(MATCH, 0, 1f))
        miniBox = buildMini()
        // 横向きでは左下に「^」ボタンを置くので、ミニプレーヤーはその分右に寄せる
        col.addView(miniBox, lin(MATCH, WRAP).apply { setMargins(px(if (land) 76f else 10f), px(4f), px(10f), px(6f)) })
        tabBar = buildTabBar()
        if (land) {
            // 横向き：タブはふだん隠し、左下の小さな「^」を押したときだけ下から出す
            root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
            tabBar.background = roundRect(if (ui.jacket) 0xF2121418.toInt() else ui.bg, 0f, px(1f), ui.line)
            tabBar.elevation = pxf(12f)
            tabBar.visibility = View.GONE
            root.addView(tabBar, FrameLayout.LayoutParams(MATCH, px(58f), Gravity.BOTTOM))
            val h = ImageView(this).apply {
                setImageDrawable(IconDrawable(Icon.UP, ui.ink))
                setPadding(px(16f), px(12f), px(16f), px(12f))
                background = pressable(roundRect(if (ui.jacket) 0x66000000 else 0xE624222A.toInt(), pxf(14f)), pxf(14f))
                contentDescription = "メニュー（再生中・曲・プレイリスト・設定）を表示"
                elevation = pxf(6f)
                setOnClickListener { setBarShown(true) }
            }
            handle = h
            root.addView(h, FrameLayout.LayoutParams(px(56f), px(44f), Gravity.BOTTOM or Gravity.START).apply {
                setMargins(px(10f), 0, 0, px(8f))
            })
        } else {
            col.addView(tabBar, lin(MATCH, px(62f)))
            root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        setContentView(root)
        applyImmersive(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive(this) // ダイアログを閉じたあとなども隠し直す
    }

    /** 横向きのときだけ：タブを出す／しまう（出してから5秒で自動的にしまう） */
    private fun setBarShown(on: Boolean) {
        if (!land) return
        main.removeCallbacks(hideBar)
        val off = px(58f).toFloat()
        tabBar.animate().cancel()
        if (on) {
            tabBar.visibility = View.VISIBLE
            tabBar.translationY = off
            tabBar.animate().translationY(0f).setDuration(180).start()
            handle?.visibility = View.GONE
            main.postDelayed(hideBar, 5000)
        } else {
            if (tabBar.visibility != View.VISIBLE) return
            tabBar.animate().translationY(off).setDuration(180).withEndAction {
                tabBar.visibility = View.GONE
                handle?.visibility = View.VISIBLE
            }.start()
        }
    }

    @Suppress("DEPRECATION")
    private fun setBars(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
    }

    private fun buildTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            if (!ui.jacket) background = roundRect(ui.bg, 0f, px(1f), ui.line)
        }
        tabItems.clear()
        for (t in Tab.values()) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressable(null, pxf(16f))
                contentDescription = t.label
                setOnClickListener {
                    if (t == Tab.LISTS && tab == Tab.LISTS) ls = LS.HOME
                    showTab(t)
                    setBarShown(false)
                }
            }
            val icon = ImageView(this)
            val label = tv(11.5f, ui.tabOff).apply { text = t.label; gravity = Gravity.CENTER; maxLines = 1 }
            item.addView(icon, lin(px(24f), px(24f)))
            item.addView(label, lin(WRAP, WRAP).apply { topMargin = px(2f) })
            bar.addView(item, lin(0, MATCH, 1f))
            tabItems += Triple(t, icon, label)
        }
        return bar
    }

    private fun updateTabBar() {
        for ((t, icon, label) in tabItems) {
            val on = t == tab
            val color = if (on) ui.accent else ui.tabOff
            icon.setImageDrawable(IconDrawable(t.icon, color))
            label.setTextColor(color)
            label.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun showTab(t: Tab) {
        tab = t
        clearRefs()
        body.removeAllViews()
        val v = when (t) {
            Tab.NOW -> buildNow()
            Tab.SONGS -> buildSongs()
            Tab.LISTS -> buildLists()
            Tab.SETTINGS -> buildSettings()
        }
        body.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        updateTabBar()
        shownPlaying = null
        miniPlaying = null
        refresh()
    }

    private fun clearRefs() {
        turntable = null; jacketArt = null; overBg = null; nowTitle = null; nowArtist = null; nowPos = null; nowChip = null
        seek = null; tCur = null; tDur = null; playBtn = null; shufBtn = null; repBtn = null
        nextRow = null; nextTitle = null; nextLen = null
        listAdapter = null; pickConfirm = null; delBtn = null
        main.removeCallbacks(disarm)
        delArmed = false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab == Tab.LISTS && ls != LS.HOME) {
            ls = if (ls == LS.PICK && findList(curListId) != null) LS.DETAIL else LS.HOME
            showTab(Tab.LISTS)
            return
        }
        if (tab != Tab.NOW) {
            showTab(Tab.NOW)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ───────────────────────── 小さな部品

    private fun tv(size: Float, color: Int, bold: Boolean = false, black: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        typeface = when {
            black -> Typeface.create("sans-serif-black", Typeface.NORMAL)
            bold -> Typeface.DEFAULT_BOLD
            else -> Typeface.DEFAULT
        }
        includeFontPadding = true
    }

    private fun iconBtn(icon: Icon, color: Int, sizeDp: Float, padDp: Float, desc: String, onClick: () -> Unit) =
        ImageView(this).apply {
            setImageDrawable(IconDrawable(icon, color))
            val p = px(padDp)
            setPadding(p, p, p, p)
            background = pressableOval(null)
            contentDescription = desc
            setOnClickListener { onClick() }
            layoutParams = lin(px(sizeDp), px(sizeDp))
        }

    private fun pill(label: String, filled: Boolean, heightDp: Float = 44f, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = if (filled) 15f else 14f
        gravity = Gravity.CENTER
        setTextColor(if (filled) ui.onAccent else ui.ink)
        typeface = if (filled) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setPadding(px(18f), 0, px(18f), 0)
        val r = pxf(heightDp / 2f)
        background = pressable(
            if (filled) roundRect(ui.accent, r)
            else roundRect(0, r, px(1f), if (ui.jacket) 0x80FFFFFF.toInt() else 0xFF4A4650.toInt()),
            r
        )
        minHeight = px(heightDp)
        setOnClickListener { onClick() }
    }

    private fun chip(label: String) = tv(12f, ui.mute).apply {
        text = label
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(px(12f), px(5f), px(12f), px(5f))
        background = if (ui.jacket) roundRect(0x47000000, pxf(14f)) else roundRect(0, pxf(14f), px(1f), 0xFF3A3640.toInt())
        if (ui.jacket) setTextColor(ui.ink)
    }

    private fun panel() = if (ui.jacket) roundRect(0x2EFFFFFF, pxf(22f), px(1f), 0x40FFFFFF) else roundRect(ui.surface, pxf(18f))

    private fun header(title: String, right: View?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(20f), px(20f), px(20f), px(12f))
        }
        row.addView(tv(28f, ui.ink, black = true).apply { text = title }, lin(0, WRAP, 1f))
        if (right != null) row.addView(right)
        return row
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun placeholderThumb(iv: ImageView, s: Song) {
        if (ui.jacket) {
            iv.background = null
            iv.setPadding(0, 0, 0, 0)
            iv.setImageBitmap(Art.scene(sceneIndex(s.title), 128, 0.16f))
        } else {
            iv.background = DiscDrawable(discColor(s.title))
            iv.setImageDrawable(null)
        }
    }

    /** 一覧の小さなジャケット。レコード版は盤の上にジャケットのラベル */
    private fun bindThumb(iv: ImageView, s: Song) {
        iv.tag = s.id
        placeholderThumb(iv, s)
        Art.thumb(this, s, if (ui.jacket) Art.ROUNDED else Art.CIRCLE) { b ->
            if (b != null && iv.tag == s.id) {
                if (!ui.jacket) {
                    val p = (iv.width.takeIf { it > 0 } ?: px(44f)) * 29 / 100
                    iv.setPadding(p, p, p, p)
                }
                iv.setImageBitmap(b)
            }
        }
    }

    private fun thumbView(sizeDp: Float) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        layoutParams = lin(px(sizeDp), px(sizeDp))
    }

    // ───────────────────────── 再生中タブ

    private fun buildNow(): View {
        if (over) return buildOverNow()
        if (land && !ui.jacket) {
            // レコード版・横向き：左半分に曲名と操作、右半分は大きなレコードで埋める（上下と右ははみ出す）
            val tt = TurntableView(this, ui.accent, bleed = true).also { turntable = it }
            val info = buildNowInfo()
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(FrameLayout(this@MainActivity).apply {
                    // 下に左下の「^」ボタンの分だけ余白をとる
                    setPadding(px(24f), px(12f), px(12f), px(52f))
                    addView(info, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
                }, lin(0, MATCH, 1f))
                addView(tt, lin(0, MATCH, 1f))
            }
        }
        val artView: View = if (mix) {
            TurntableView(this, ui.accent, sleeve = true).also {
                turntable = it
                it.contentDescription = "ジャケットと、後ろで回るレコード"
            }
        } else if (ui.jacket) {
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = roundOutline(pxf(24f))
                clipToOutline = true
                elevation = pxf(16f)
                jacketArt = this
            }
        } else {
            TurntableView(this, ui.accent).also { turntable = it }
        }
        val box = if (mix) FrameLayout(this).apply {
            addView(artView, FrameLayout.LayoutParams(MATCH, MATCH))
        } else SquareBox(this).apply {
            clipToPadding = false
            clipChildren = false
            addView(artView, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        val info = buildNowInfo()
        return if (land) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(20f), px(16f), px(20f), px(8f))
                clipChildren = false
                addView(box, lin(0, MATCH, 0.9f))
                addView(info, lin(0, WRAP, 1.1f).apply { marginStart = px(24f) })
            }
        } else {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(22f), px(22f), px(22f), px(8f))
                clipChildren = false
                addView(box, lin(MATCH, 0, 1f))
                addView(info, lin(MATCH, WRAP).apply { topMargin = px(18f) })
            }
        }
    }

    /** 5 ジャケット＋パネル：ぼかしたジャケットを画面いっぱいに敷き、大きなジャケットの手前に半透明の操作パネルを重ねる */
    private fun buildOverNow(): View {
        val root = FrameLayout(this)
        overBg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(overBg, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(View(this).apply { setBackgroundColor(0x4D000000) }, FrameLayout.LayoutParams(MATCH, MATCH))

        val panel = FrameLayout(this).apply {
            background = roundRect(0x99101418.toInt(), pxf(26f), px(1f), 0x40FFFFFF)
            setPadding(px(18f), px(16f), px(18f), px(12f))
            addView(buildNowInfo(), FrameLayout.LayoutParams(MATCH, WRAP))
        }
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = roundOutline(pxf(18f))
            clipToOutline = true
            elevation = pxf(14f)
            contentDescription = "ジャケット（タップで操作パネルを隠す・出す）"
            jacketArt = this
            setOnClickListener {
                val show = panel.visibility != View.VISIBLE
                panel.animate().cancel()
                if (show) {
                    panel.alpha = 0f
                    panel.visibility = View.VISIBLE
                    panel.animate().alpha(1f).setDuration(200).start()
                } else {
                    panel.animate().alpha(0f).setDuration(200).withEndAction { panel.visibility = View.INVISIBLE }.start()
                }
            }
        }
        val box = SquareBox(this).apply {
            clipChildren = false
            clipToPadding = false
            addView(art, FrameLayout.LayoutParams(WRAP, WRAP,
                if (land) Gravity.CENTER_VERTICAL or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        val content = if (land) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                setPadding(px(20f), px(16f), px(20f), px(16f))
                addView(box, lin(0, MATCH, 0.85f))
                // パネルをジャケットの右側に少し重ねる
                addView(panel, lin(0, WRAP, 1.15f).apply { marginStart = -px(40f) })
            }
        } else {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                setPadding(px(18f), px(18f), px(18f), px(12f))
                addView(box, lin(MATCH, 0, 1f))
                // パネルをジャケットの下の部分に重ねる
                addView(panel, lin(MATCH, WRAP).apply { topMargin = -px(56f) })
            }
        }
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        return root
    }

    private fun buildNowInfo(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nowPos = tv(13f, ui.mute).also { top.addView(it, lin(0, WRAP, 1f)) }
        nowChip = chip("").also { top.addView(it, lin(WRAP, WRAP).apply { marginStart = px(8f) }) }
        col.addView(top)
        nowTitle = tv(if (land) 22f else 26f, ui.ink, black = true).apply { maxLines = if (land) 1 else 2; ellipsize = TextUtils.TruncateAt.END }
        col.addView(nowTitle, lin(MATCH, WRAP).apply { topMargin = px(10f) })
        nowArtist = tv(15f, ui.mute).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(nowArtist, lin(MATCH, WRAP).apply { topMargin = px(2f) })

        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(ui.accent)
            progressBackgroundTintList = ColorStateList.valueOf(ui.track)
            thumbTintList = ColorStateList.valueOf(ui.accent)
            contentDescription = "再生位置"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val c = controller ?: return
                    if (fromUser && c.duration > 0) tCur?.text = fmtMs(c.duration * p / 1000)
                }

                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }

                override fun onStopTrackingTouch(s: SeekBar) {
                    dragging = false
                    val c = controller ?: return
                    if (c.duration > 0) c.seekTo(c.duration * s.progress / 1000)
                }
            })
        }
        controls.addView(seek, lin(MATCH, px(36f)))
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(4f), 0, px(4f), 0) }
        tCur = tv(12f, ui.mute).also { times.addView(it, lin(0, WRAP, 1f)) }
        tDur = tv(12f, ui.mute).also { times.addView(it) }
        controls.addView(times)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // 再生ボタンの枠だけ広くして、狭い画面でも丸がつぶれないようにする
        fun cell(v: View, weight: Float = 1f) {
            val f = FrameLayout(this)
            f.addView(v, FrameLayout.LayoutParams(v.layoutParams.width, v.layoutParams.height, Gravity.CENTER))
            row.addView(f, lin(0, WRAP, weight))
        }
        shufBtn = iconBtn(Icon.SHUFFLE, ui.mute, 48f, 12f, "シャッフル") {
            controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
        }
        repBtn = iconBtn(Icon.REPEAT, ui.mute, 48f, 12f, "リピート") {
            controller?.let {
                it.repeatMode = when (it.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
        }
        playBtn = iconBtn(Icon.PLAY, ui.onAccent, if (land) 64f else 72f, if (land) 19f else 22f, "再生") { togglePlay() }.apply {
            background = pressableOval(oval(ui.accent))
            elevation = pxf(4f)
        }
        cell(shufBtn!!)
        cell(iconBtn(Icon.PREV, ui.ink, 48f, 12f, "前の曲") { controller?.seekToPrevious() })
        cell(playBtn!!, 1.7f)
        cell(iconBtn(Icon.NEXT, ui.ink, 48f, 12f, "次の曲") { controller?.seekToNext() })
        cell(repBtn!!)
        controls.addView(row, lin(MATCH, WRAP).apply { topMargin = px(6f) })

        if (ui.jacket && !over) {
            controls.background = panel()
            controls.setPadding(px(14f), px(10f), px(14f), px(12f))
        }
        col.addView(controls, lin(MATCH, WRAP).apply { topMargin = px(14f) })

        if (land) return col // 横向きは高さが足りないので「次の曲」は出さない
        val next = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(12f), 0, 0)
        }
        next.addView(tv(12f, ui.mute).apply { text = "次の曲" })
        nextTitle = tv(14f, ui.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        next.addView(nextTitle, lin(0, WRAP, 1f).apply { marginStart = px(12f); marginEnd = px(8f) })
        nextLen = tv(13f, ui.mute).also { next.addView(it) }
        if (!ui.jacket) {
            col.addView(View(this).apply { setBackgroundColor(ui.line) }, lin(MATCH, px(1f)).apply { topMargin = px(12f) })
        }
        nextRow = next
        col.addView(next)
        return col
    }

    private fun refreshNow(c: Player?) {
        val title = nowTitle ?: return
        val has = c != null && c.mediaItemCount > 0
        val m = c?.mediaMetadata
        title.text = m?.title ?: "曲を選んでください"
        nowArtist?.text = m?.artist ?: if (has) "" else "「曲」タブで曲を選ぶと、ここで再生されます"
        nowPos?.text = if (has) "いま再生中 · ${c!!.currentMediaItemIndex + 1} / ${c.mediaItemCount}" else "停止中"
        nowChip?.apply {
            text = Prefs.queueName(this@MainActivity).ifEmpty { "すべての曲" }
            visibility = if (has) View.VISIBLE else View.GONE
        }
        val playing = c?.isPlaying == true
        if (shownPlaying != playing) {
            shownPlaying = playing
            playBtn?.setImageDrawable(IconDrawable(if (playing) Icon.PAUSE else Icon.PLAY, ui.onAccent))
            playBtn?.contentDescription = if (playing) "一時停止" else "再生"
        }
        val shuf = c?.shuffleModeEnabled == true
        shufBtn?.setImageDrawable(IconDrawable(Icon.SHUFFLE, if (shuf) ui.accent else ui.mute))
        shufBtn?.alpha = if (shuf || !ui.jacket) 1f else 0.7f
        val rep = c?.repeatMode ?: Player.REPEAT_MODE_OFF
        repBtn?.setImageDrawable(
            IconDrawable(if (rep == Player.REPEAT_MODE_ONE) Icon.REPEAT_ONE else Icon.REPEAT, if (rep != Player.REPEAT_MODE_OFF) ui.accent else ui.mute)
        )
        repBtn?.alpha = if (rep != Player.REPEAT_MODE_OFF || !ui.jacket) 1f else 0.7f
        repBtn?.contentDescription = when (rep) {
            Player.REPEAT_MODE_ONE -> "リピート：1曲"
            Player.REPEAT_MODE_ALL -> "リピート：全曲"
            else -> "リピート：なし"
        }
        val ni = c?.nextMediaItemIndex ?: -1
        if (c != null && ni >= 0 && ni < c.mediaItemCount) {
            val item = c.getMediaItemAt(ni)
            nextTitle?.text = item.mediaMetadata.title ?: ""
            nextLen?.text = item.mediaId.toLongOrNull()?.let { byId[it] }?.let { fmtMs(it.durationMs) } ?: ""
            nextRow?.visibility = View.VISIBLE
        } else {
            nextRow?.visibility = View.INVISIBLE
        }
        turntable?.playing = playing
        turntable?.hasTrack = has
    }

    // ───────────────────────── ジャケット画像と背景の色

    private fun updateArt(c: Player?) {
        val m = c?.mediaMetadata
        val data = m?.artworkData
        val seed = "${m?.title ?: ""}"
        val key = data?.contentHashCode() ?: (seed.hashCode() xor 0x5bd1e995)
        if (key == artKey) {
            applyArtToViews()
            return
        }
        artKey = key
        artSeed = seed
        if (data == null) {
            setArt(null, Art.tintOf(null, seed))
            return
        }
        val jacket = ui.jacket
        Thread {
            val b = Art.decodeScaled(data, 900)
            val t = if (jacket) Art.tintOf(b, seed) else null
            runOnUiThread { if (artKey == key && !isDestroyed) setArt(b, t) }
        }.start()
    }

    private fun setArt(b: Bitmap?, t: Tint?) {
        art = b
        applyArtToViews()
        if (ui.jacket && t != null) {
            glow?.setTint(t, true)
            setBars(t.bg)
        }
    }

    private fun applyArtToViews() {
        val a = art
        overBg?.let { bg ->
            // 小さく縮めてから引き伸ばすと、ぼかしたような背景になる（どのAndroidでも動いて軽い）
            val src = a ?: Art.scene(sceneIndex(artSeed), 128)
            bg.setImageBitmap(Bitmap.createScaledBitmap(src, 24, 24, true))
        }
        turntable?.fallback = if (mix) Art.scene(sceneIndex(artSeed), 600) else null
        turntable?.art = a
        jacketArt?.setImageBitmap(a ?: Art.scene(sceneIndex(artSeed), 600))
        if (ui.jacket) {
            miniArt.setImageBitmap(a ?: Art.scene(sceneIndex(artSeed), 128))
        } else {
            if (a != null) {
                miniArt.background = DiscDrawable(ui.accent)
                miniArt.setImageBitmap(a)
            } else {
                miniArt.background = DiscDrawable(discColor(artSeed))
                miniArt.setImageDrawable(null)
            }
        }
    }

    // ───────────────────────── ミニプレーヤー

    private fun buildMini(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pressable(panel(), pxf(18f))
            setOnClickListener { showTab(Tab.NOW) }
            contentDescription = "再生中の画面を開く"
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(8f), px(6f), px(6f))
        }
        miniArt = thumbView(44f).apply {
            clipToOutline = true
            outlineProvider = if (ui.jacket) roundOutline(pxf(10f)) else ovalOutline
        }
        row.addView(miniArt)
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        miniTitle = tv(14f, ui.ink, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        miniArtist = tv(12f, ui.mute).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        texts.addView(miniTitle)
        texts.addView(miniArtist)
        row.addView(texts, lin(0, WRAP, 1f).apply { marginStart = px(12f); marginEnd = px(6f) })
        miniPlay = iconBtn(Icon.PLAY, ui.onAccent, 44f, 13f, "再生") { togglePlay() }.apply {
            background = pressableOval(oval(ui.accent))
        }
        row.addView(miniPlay)
        row.addView(iconBtn(Icon.NEXT, ui.ink, 44f, 12f, "次の曲") { controller?.seekToNext() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = px(4f)
        })
        box.addView(row)
        miniBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(ui.accent)
            progressBackgroundTintList = ColorStateList.valueOf(ui.track)
        }
        box.addView(miniBar, lin(MATCH, px(3f)).apply { setMargins(px(16f), 0, px(16f), px(6f)) })
        return box
    }

    private fun refreshMini(c: Player?) {
        val has = c != null && c.mediaItemCount > 0
        miniBox.visibility = if (has && tab != Tab.NOW) View.VISIBLE else View.GONE
        if (!has) return
        val m = c!!.mediaMetadata
        miniTitle.text = m.title ?: ""
        miniArtist.text = m.artist ?: ""
        val playing = c.isPlaying
        if (miniPlaying != playing) {
            miniPlaying = playing
            miniPlay.setImageDrawable(IconDrawable(if (playing) Icon.PAUSE else Icon.PLAY, ui.onAccent))
            miniPlay.contentDescription = if (playing) "一時停止" else "再生"
        }
    }

    // ───────────────────────── 曲タブ

    private fun filtered(): List<Song> {
        val q = query.trim()
        if (q.isEmpty()) return songs
        return songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
    }

    private fun buildSongs(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(header("曲", chip("${songs.size}曲")))
        val search = EditText(this).apply {
            setText(query)
            hint = "曲名・アーティストで検索"
            setHintTextColor(if (ui.jacket) 0xB3FFFFFF.toInt() else 0xFF8A848F.toInt())
            setTextColor(ui.ink)
            textSize = 15f
            isSingleLine = true
            background = roundRect(if (ui.jacket) 0x47000000 else ui.surface, pxf(14f))
            setPadding(px(14f), 0, px(14f), 0)
            compoundDrawablePadding = px(10f)
            val d = IconDrawable(Icon.SEARCH, ui.mute)
            d.setBounds(0, 0, px(20f), px(20f))
            setCompoundDrawables(d, null, null, null)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    (listAdapter as? SongsAdapter)?.update(filtered())
                }
            })
        }
        col.addView(search, lin(MATCH, px(48f)).apply { setMargins(px(16f), 0, px(16f), px(8f)) })

        if (songs.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply {
                text = libraryMessage
                setPadding(px(22f), px(16f), px(22f), 0)
                setLineSpacing(0f, 1.4f)
            })
            return col
        }
        val adapter = SongsAdapter(filtered())
        listAdapter = adapter
        val lv = ListView(this).apply {
            divider = null
            setSelector(android.R.color.transparent)
            clipToPadding = false
            setPadding(px(8f), 0, px(8f), px(if (land) 56f else 8f))
            this.adapter = adapter
        }
        col.addView(lv, lin(MATCH, 0, 1f))
        return col
    }

    private fun currentMediaId(): String? = controller?.currentMediaItem?.mediaId

    private inner class Row(kind: Int) {
        val root = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(7f), px(6f), px(7f))
            minimumHeight = px(60f)
        }
        val no: TextView? = if (kind == DETAIL) tv(13f, ui.mute).apply { gravity = Gravity.CENTER } else null
        val box: ImageView? = if (kind == PICK) ImageView(this@MainActivity) else null
        val thumb = thumbView(44f).apply {
            clipToOutline = true
            outlineProvider = if (ui.jacket) roundOutline(pxf(9f)) else ovalOutline
        }
        val title = tv(15f, ui.ink, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val sub = tv(12f, ui.mute).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val len: TextView? = if (kind != DETAIL) tv(13f, ui.mute) else null
        val up: ImageView? = if (kind == DETAIL) iconBtn(Icon.UP, ui.mute, 44f, 12f, "上へ") {} else null
        val rm: ImageView? = if (kind == DETAIL) iconBtn(Icon.CLOSE, ui.mute, 44f, 12f, "外す") {} else null

        init {
            no?.let { root.addView(it, lin(px(24f), WRAP)) }
            box?.let { root.addView(it, lin(px(24f), px(24f)).apply { marginEnd = px(12f) }) }
            root.addView(thumb, lin(px(44f), px(44f)).apply { if (no != null) marginStart = px(6f) })
            val texts = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(title)
            texts.addView(sub)
            root.addView(texts, lin(0, WRAP, 1f).apply { marginStart = px(12f); marginEnd = px(8f) })
            len?.let { root.addView(it, lin(WRAP, WRAP).apply { marginEnd = px(6f) }) }
            up?.let { root.addView(it) }
            rm?.let { root.addView(it) }
            root.tag = this
        }

        fun highlight(on: Boolean) {
            root.background = pressable(
                if (on) {
                    if (ui.jacket) roundRect(0x47000000, pxf(14f), px(1f), 0x99FFFFFF.toInt()) else roundRect(ui.surface, pxf(14f))
                } else null,
                pxf(14f)
            )
            title.setTextColor(if (on && !ui.jacket) ui.accent else ui.ink)
        }
    }

    private inner class SongsAdapter(private var items: List<Song>) : BaseAdapter() {
        fun update(n: List<Song>) {
            items = n
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id

        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
            val row = (convertView?.tag as? Row) ?: Row(NORMAL)
            val s = items[position]
            row.title.text = s.title
            row.sub.text = s.artist.ifEmpty { "アーティスト不明" }
            row.len?.text = fmtMs(s.durationMs)
            bindThumb(row.thumb, s)
            row.highlight(s.id.toString() == currentMediaId())
            row.root.setOnClickListener {
                val q = query.trim()
                playQueue(items, position, if (q.isEmpty()) "すべての曲" else "検索：$q", -1L)
            }
            row.root.setOnLongClickListener {
                addToListDialog(s)
                true
            }
            return row.root
        }
    }

    private fun playQueue(items: List<Song>, index: Int, name: String, listId: Long) {
        val c = controller
        if (c == null) {
            toast("再生の準備中です。もう一度押してください")
            return
        }
        if (items.isEmpty()) return
        Prefs.setQueue(this, name, listId)
        c.setMediaItems(items.map { it.toMediaItem() }, index.coerceIn(0, items.size - 1), 0L)
        c.prepare()
        c.play()
    }

    // ───────────────────────── プレイリストタブ

    private fun findList(id: Long) = lists.firstOrNull { it.id == id }

    private fun songsOf(p: Playlist) = p.items.mapNotNull { byId[it.songId] }

    private fun metaOf(p: Playlist): String {
        val ss = songsOf(p)
        return "${ss.size}曲 · ${minutesText(ss.sumOf { it.durationMs })}"
    }

    private fun savePlaylists() = PlaylistStore.save(this, lists)

    private fun buildLists(): View {
        val p = findList(curListId)
        if (p == null && ls != LS.HOME) ls = LS.HOME
        return when (ls) {
            LS.HOME -> buildListHome()
            LS.DETAIL -> buildDetail(p!!)
            LS.PICK -> buildPick(p!!)
        }
    }

    private fun buildListHome(): View {
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(if (land) 60f else 16f)) }
        scroll.addView(col)
        col.addView(header("プレイリスト", tv(13f, ui.ink, bold = true).apply {
            text = "書き出し・読み込み"
            minHeight = px(44f)
            gravity = Gravity.CENTER
            setPadding(px(12f), 0, px(12f), 0)
            background = pressable(roundRect(if (ui.jacket) 0x47000000 else ui.surface, pxf(18f)), pxf(18f))
            setOnClickListener { backupDialog() }
        }))
        val add = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val stroke = if (ui.jacket) 0x99FFFFFF.toInt() else 0xFF4A4650.toInt()
            background = pressable(roundRect(0, pxf(16f), px(2f), stroke, pxf(7f), pxf(5f)), pxf(16f))
            contentDescription = "新しいプレイリストを作る"
            setOnClickListener {
                createDialog { np ->
                    curListId = np.id
                    picks.clear()
                    ls = LS.PICK
                    showTab(Tab.LISTS)
                }
            }
        }
        add.addView(ImageView(this).apply { setImageDrawable(IconDrawable(Icon.PLUS, ui.accent)) }, lin(px(22f), px(22f)))
        add.addView(tv(16f, ui.ink, bold = true).apply { text = "新しいプレイリスト" }, lin(WRAP, WRAP).apply { marginStart = px(10f) })
        col.addView(add, lin(MATCH, px(64f)).apply { setMargins(px(16f), 0, px(16f), px(14f)) })

        if (lists.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply {
                text = "まだプレイリストがありません。\n上のボタンから作るか、「曲」タブで曲を長押しして追加できます。"
                setLineSpacing(0f, 1.5f)
                setPadding(px(22f), px(8f), px(22f), 0)
            })
            return scroll
        }
        var row: LinearLayout? = null
        lists.forEachIndexed { i, pl ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                col.addView(row, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(12f)) })
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), px(12f), px(12f), px(12f))
                background = pressable(if (ui.jacket) roundRect(0x47000000, pxf(18f)) else roundRect(ui.surface, pxf(18f)), pxf(18f))
                contentDescription = pl.name
                setOnClickListener {
                    curListId = pl.id
                    ls = LS.DETAIL
                    showTab(Tab.LISTS)
                }
            }
            card.addView(MosaicView(this, !ui.jacket).apply { set(songsOf(pl)) }, lin(MATCH, WRAP))
            card.addView(tv(15f, ui.ink, bold = true).apply {
                text = pl.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, lin(MATCH, WRAP).apply { topMargin = px(10f) })
            card.addView(tv(12f, ui.mute).apply { text = metaOf(pl) })
            row!!.addView(card, lin(0, WRAP, 1f).apply { if (i % 2 == 1) marginStart = px(12f) })
        }
        if (lists.size % 2 == 1) row!!.addView(View(this), lin(0, 1, 1f).apply { marginStart = px(12f) })
        return scroll
    }

    private fun buildDetail(p: Playlist): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(12f), px(20f), px(10f)) }
        head.addView(tv(14f, ui.mute).apply {
            text = "← プレイリスト"
            minHeight = px(40f)
            gravity = Gravity.CENTER_VERTICAL
            background = pressable(null, pxf(12f))
            setOnClickListener { ls = LS.HOME; showTab(Tab.LISTS) }
        })
        head.addView(tv(28f, ui.ink, black = true).apply { text = p.name })
        val visible = p.items.mapNotNull { e -> byId[e.songId]?.let { e to it } }
        detailEntries = visible
        val missing = p.items.size - visible.size
        head.addView(tv(13f, ui.mute).apply { text = metaOf(p) }, lin(WRAP, WRAP).apply { topMargin = px(4f) })

        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(pill("すべて再生", true) {
            val ss = visible.map { it.second }
            if (ss.isEmpty()) toast("まず曲を追加してください") else {
                controller?.shuffleModeEnabled = false
                playQueue(ss, 0, "プレイリスト · ${p.name}", p.id)
            }
        })
        r1.addView(pill("シャッフル", false) {
            val ss = visible.map { it.second }
            if (ss.isEmpty()) toast("まず曲を追加してください") else {
                controller?.shuffleModeEnabled = true
                playQueue(ss, (ss.indices).random(), "プレイリスト · ${p.name}", p.id)
            }
        }, lin(WRAP, WRAP).apply { marginStart = px(8f) })
        head.addView(r1, lin(MATCH, WRAP).apply { topMargin = px(12f) })

        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(pill("＋ 曲を追加", false, 40f) {
            picks.clear()
            ls = LS.PICK
            showTab(Tab.LISTS)
        })
        r2.addView(pill("名前を変更", false, 40f) { renameDialog(p) }, lin(WRAP, WRAP).apply { marginStart = px(8f) })
        val del = pill("削除", false, 40f) {
            if (!delArmed) {
                delArmed = true
                delBtn?.let { styleDelete(it) }
                main.removeCallbacks(disarm)
                main.postDelayed(disarm, 3000)
            } else {
                lists.remove(p)
                savePlaylists()
                toast("「${p.name}」を削除しました（曲のファイルはそのままです）")
                ls = LS.HOME
                showTab(Tab.LISTS)
            }
        }
        delBtn = del
        styleDelete(del)
        r2.addView(del, lin(WRAP, WRAP).apply { marginStart = px(8f) })
        head.addView(r2, lin(MATCH, WRAP).apply { topMargin = px(8f) })

        if (missing > 0) {
            head.addView(tv(12.5f, ui.mute).apply {
                text = "見つからない曲が${missing}曲あります（ファイルが戻れば自動でつながります）"
                setPadding(0, px(10f), 0, 0)
            })
        }
        col.addView(head)

        if (visible.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply {
                text = "まだ曲が入っていません。「＋ 曲を追加」から選んでください。"
                setPadding(px(22f), px(16f), px(22f), 0)
                setLineSpacing(0f, 1.4f)
            })
            return col
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = detailEntries.size
            override fun getItem(position: Int) = detailEntries[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                val row = (convertView?.tag as? Row) ?: Row(DETAIL)
                val (entry, s) = detailEntries[position]
                row.no?.text = "${position + 1}"
                row.title.text = s.title
                row.sub.text = listOf(s.artist, fmtMs(s.durationMs)).filter { it.isNotEmpty() }.joinToString(" · ")
                bindThumb(row.thumb, s)
                row.highlight(Prefs.queueList(this@MainActivity) == p.id && s.id.toString() == currentMediaId())
                row.root.setOnClickListener {
                    controller?.shuffleModeEnabled = false
                    playQueue(detailEntries.map { it.second }, position, "プレイリスト · ${p.name}", p.id)
                }
                row.root.setOnLongClickListener(null)
                row.up?.apply {
                    isEnabled = position > 0
                    alpha = if (position > 0) 1f else 0.3f
                    contentDescription = "${s.title}を1つ上へ"
                    setOnClickListener { moveUp(p, position) }
                }
                row.rm?.apply {
                    contentDescription = "${s.title}をプレイリストから外す"
                    setOnClickListener {
                        p.items.remove(entry)
                        savePlaylists()
                        showTab(Tab.LISTS)
                    }
                }
                return row.root
            }
        }
        listAdapter = adapter
        col.addView(ListView(this).apply {
            divider = null
            setSelector(android.R.color.transparent)
            setPadding(px(8f), 0, px(8f), px(if (land) 56f else 8f))
            clipToPadding = false
            this.adapter = adapter
        }, lin(MATCH, 0, 1f))
        return col
    }

    private fun moveUp(p: Playlist, k: Int) {
        if (k <= 0 || k >= detailEntries.size) return
        val a = p.items.indexOf(detailEntries[k].first)
        val b = p.items.indexOf(detailEntries[k - 1].first)
        if (a < 0 || b < 0) return
        val t = p.items[a]
        p.items[a] = p.items[b]
        p.items[b] = t
        savePlaylists()
        showTab(Tab.LISTS)
    }

    private fun styleDelete(v: TextView) {
        val r = pxf(20f)
        if (delArmed) {
            v.text = "もう一度押すと削除"
            v.setTextColor(if (ui.jacket) 0xFF7A1F1F.toInt() else ui.onAccent)
            v.background = pressable(roundRect(if (ui.jacket) Color.WHITE else ui.accent, r), r)
        } else {
            v.text = "削除"
            v.setTextColor(ui.mute)
            v.background = pressable(null, r)
        }
    }

    private fun buildPick(p: Playlist): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(20f), px(20f), px(10f)) }
        head.addView(tv(24f, ui.ink, black = true).apply { text = "曲を追加" })
        head.addView(tv(13f, ui.mute).apply { text = "「${p.name}」に入れる曲を選んでください" }, lin(WRAP, WRAP).apply { topMargin = px(4f) })
        col.addView(head)
        if (songs.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply { text = libraryMessage; setPadding(px(22f), px(12f), px(22f), 0) }, lin(MATCH, 0, 1f))
        } else {
            val inList = p.items.map { it.songId }.toHashSet()
            val adapter = object : BaseAdapter() {
                override fun getCount() = songs.size
                override fun getItem(position: Int) = songs[position]
                override fun getItemId(position: Int) = songs[position].id
                override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                    val row = (convertView?.tag as? Row) ?: Row(PICK)
                    val s = songs[position]
                    val on = s.id in picks
                    row.title.text = s.title
                    row.sub.text = s.artist.ifEmpty { "アーティスト不明" } + if (s.id in inList) " · 追加済み" else ""
                    row.len?.text = fmtMs(s.durationMs)
                    bindThumb(row.thumb, s)
                    row.highlight(on)
                    row.title.setTextColor(ui.ink)
                    row.box?.apply {
                        background = if (on) roundRect(ui.accent, pxf(7f))
                        else roundRect(0, pxf(7f), px(2f), if (ui.jacket) 0x99FFFFFF.toInt() else 0xFF5A5560.toInt())
                        setImageDrawable(if (on) IconDrawable(Icon.CHECK, ui.onAccent) else null)
                        setPadding(px(3f), px(3f), px(3f), px(3f))
                    }
                    row.root.contentDescription = s.title + if (on) "（選択中）" else ""
                    row.root.setOnClickListener {
                        if (on) picks.remove(s.id) else picks.add(s.id)
                        notifyDataSetChanged()
                        updatePickButton()
                    }
                    row.root.setOnLongClickListener(null)
                    return row.root
                }
            }
            listAdapter = adapter
            col.addView(ListView(this).apply {
                divider = null
                setSelector(android.R.color.transparent)
                setPadding(px(8f), 0, px(8f), 0)
                this.adapter = adapter
            }, lin(MATCH, 0, 1f))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(if (land) 76f else 16f), px(10f), px(16f), px(6f))
        }
        bar.addView(pill("キャンセル", false, 52f) {
            picks.clear()
            ls = LS.DETAIL
            showTab(Tab.LISTS)
        })
        val ok = pill("", true, 52f) {
            if (picks.isEmpty()) return@pill
            val have = p.items.map { it.songId }.toHashSet()
            var added = 0
            for (id in picks) {
                if (id in have) continue
                val s = byId[id] ?: continue
                p.items += Entry(s.id, s.key)
                added++
            }
            savePlaylists()
            picks.clear()
            toast(if (added > 0) "${added}曲を追加しました" else "選んだ曲はすでに入っています")
            ls = LS.DETAIL
            showTab(Tab.LISTS)
        }
        pickConfirm = ok
        bar.addView(ok, lin(0, WRAP, 1f).apply { marginStart = px(10f) })
        col.addView(bar)
        updatePickButton()
        return col
    }

    private fun updatePickButton() {
        val b = pickConfirm ?: return
        b.text = if (picks.isEmpty()) "曲を選んでください" else "${picks.size}曲を追加"
        b.isEnabled = picks.isNotEmpty()
        b.alpha = if (picks.isEmpty()) 0.5f else 1f
    }

    private fun nameField(initial: String): Pair<FrameLayout, EditText> {
        val edit = EditText(this).apply {
            setText(initial)
            setSelection(initial.length)
            hint = "例：朝に聴く"
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(30))
        }
        val box = FrameLayout(this).apply {
            setPadding(px(22f), px(8f), px(22f), 0)
            addView(edit)
        }
        return box to edit
    }

    private fun createDialog(onCreated: (Playlist) -> Unit) {
        val (box, edit) = nameField("")
        val d = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("新しいプレイリスト")
            .setView(box)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("作成", null)
            .create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = edit.text.toString().trim()
                if (name.isEmpty()) {
                    edit.error = "名前を入れてください"
                    return@setOnClickListener
                }
                val np = Playlist(PlaylistStore.nextId(lists), name, mutableListOf())
                lists.add(np)
                savePlaylists()
                d.dismiss()
                onCreated(np)
            }
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
        edit.requestFocus()
    }

    private fun renameDialog(p: Playlist) {
        val (box, edit) = nameField(p.name)
        val d = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("名前を変更")
            .setView(box)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("変更", null)
            .create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = edit.text.toString().trim()
                if (name.isEmpty()) {
                    edit.error = "名前を入れてください"
                    return@setOnClickListener
                }
                p.name = name
                savePlaylists()
                if (Prefs.queueList(this) == p.id) Prefs.setQueue(this, "プレイリスト · $name", p.id)
                d.dismiss()
                showTab(Tab.LISTS)
            }
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
    }

    /** 曲タブで長押ししたとき：どのプレイリストに入れるか選ぶ */
    private fun addToListDialog(s: Song) {
        val names = lists.map { it.name } + "＋ 新しいプレイリスト"
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("「${s.title}」を追加")
            .setItems(names.toTypedArray()) { _, which ->
                if (which == lists.size) {
                    createDialog { np ->
                        np.items += Entry(s.id, s.key)
                        savePlaylists()
                        toast("「${np.name}」を作って追加しました")
                    }
                } else {
                    val p = lists[which]
                    if (p.items.any { it.songId == s.id }) {
                        toast("「${p.name}」にはすでに入っています")
                    } else {
                        p.items += Entry(s.id, s.key)
                        savePlaylists()
                        toast("「${p.name}」に追加しました")
                    }
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    // ───────────────────────── 設定タブ

    private fun buildSettings(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(if (land) 60f else 24f)) }
        scroll.addView(col)
        col.addView(header("設定", null))

        fun section(t: String) = col.addView(tv(13f, ui.mute, bold = true).apply {
            text = t
            setPadding(px(22f), px(14f), px(22f), px(8f))
        })

        section("デザイン")
        val cur = Prefs.look(this)
        var looks = LinearLayout(this)
        listOf(
            Looks.RECORD to "1 レコード", Looks.JACKET to "4 ジャケット色",
            Looks.MIX to "1+4 ミックス", Looks.OVER to "5 ジャケット＋パネル"
        ).forEachIndexed { i, (key, label) ->
            if (i % 2 == 0) {
                looks = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16f), 0, px(16f), px(8f)) }
                col.addView(looks)
            }
            val on = cur == key
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(10f), px(10f), px(10f), px(12f))
                val stroke = if (on) ui.accent else if (ui.jacket) 0x40FFFFFF else 0xFF3A3640.toInt()
                background = pressable(roundRect(if (ui.jacket) 0x33000000 else ui.surface, pxf(18f), px(if (on) 3f else 1f), stroke), pxf(18f))
                contentDescription = label + if (on) "（使用中）" else ""
                setOnClickListener {
                    if (!on) {
                        Prefs.setLook(this@MainActivity, key)
                        recreate()
                    }
                }
            }
            card.addView(LookPreview(key), lin(MATCH, px(120f)))
            card.addView(tv(13f, ui.ink, bold = true).apply {
                text = label
                gravity = Gravity.CENTER
            }, lin(MATCH, WRAP).apply { topMargin = px(8f) })
            card.addView(tv(12f, if (on) ui.accent else ui.mute).apply {
                text = if (on) "使用中" else "タップで切り替え"
                gravity = Gravity.CENTER
            })
            looks.addView(card, lin(0, WRAP, 1f).apply { if (i % 2 == 1) marginStart = px(8f) })
        }

        section("表示")
        val full = Switch(this).apply {
            text = "全画面表示（上の時計・電池と、下のホームボタンを隠す）"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.immersive(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { b, on ->
                Prefs.setImmersive(this@MainActivity, on)
                (b as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
                applyImmersive(this@MainActivity)
            }
        }
        col.addView(full, lin(MATCH, WRAP).apply { setMargins(px(18f), 0, px(18f), 0) })
        col.addView(tv(13f, ui.mute).apply {
            text = "隠しているあいだも、画面の上下の端から内側へスワイプすると一時的に表示されます。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(2f), px(22f), px(4f))
        })

        section("ロック画面")
        val sw = Switch(this).apply {
            text = "再生中の曲のジャケットを、ロック画面の壁紙にする"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.wallpaper(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { b, on ->
                Prefs.setWallpaper(this@MainActivity, on)
                (b as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
                if (on) controller?.mediaMetadata?.let { WallpaperHelper.apply(this@MainActivity, it, force = true) }
            }
        }
        col.addView(sw, lin(MATCH, WRAP).apply { setMargins(px(18f), 0, px(18f), px(6f)) })
        col.addView(pill("ロック画面用の操作画面を開く", false, 48f) {
            startActivity(Intent(this, LockPlayerActivity::class.java))
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })

        section("プレイリストのバックアップ")
        col.addView(tv(13.5f, ui.mute).apply {
            text = "プレイリストを小さなテキストファイル（.m3u8、1件数KB）として書き出せます。曲のファイルは入りません。入れ直しや機種変更のときは、読み込むと元に戻ります。"
            setLineSpacing(0f, 1.5f)
            setPadding(px(22f), 0, px(22f), px(6f))
        })
        col.addView(pill("書き出し・読み込み", false, 44f) { backupDialog() },
            lin(WRAP, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })

        section("アプリの更新")
        col.addView(tv(14f, ui.ink).apply {
            text = "いまの版：${Updater.installedVersion(this@MainActivity)}"
            setPadding(px(22f), 0, px(22f), px(4f))
        })
        col.addView(pill("更新を確認", false, 44f) { checkUpdate() },
            lin(WRAP, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })

        section("ライブラリ")
        col.addView(tv(14f, ui.ink).apply {
            text = "${songs.size}曲（Musicフォルダなどから自動で読み込み）\nプレイリスト ${lists.size}件"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), 0, px(22f), px(8f))
        })
        col.addView(pill("曲を読み込み直す", false, 44f) {
            Art.forget()
            load()
            toast("読み込み直しています")
        }, lin(WRAP, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })

        section("プレイリストについて")
        col.addView(tv(13.5f, ui.mute).apply {
            text = "プレイリストは、曲の目印（番号と曲名など）だけを保存しています。曲のファイルはコピーしないので、容量はほとんど増えません。\n" +
                "PCから曲を入れ直して番号が変わっても、曲名・アーティスト・長さで自動的につなぎ直します。"
            setLineSpacing(0f, 1.5f)
            setPadding(px(22f), 0, px(22f), 0)
        })
        return scroll
    }

    /** 設定画面のデザイン見本 */
    private inner class LookPreview(private val key: String) : View(this@MainActivity) {
        private val jacket = key != Looks.RECORD
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f) return
            r.set(0f, 0f, w, h)
            if (jacket) {
                p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h, 0xFFC4653F.toInt(), 0xFF0C4A54.toInt(), android.graphics.Shader.TileMode.CLAMP)
                c.drawRoundRect(r, pxf(12f), pxf(12f), p)
                p.shader = null
                val s = h * 0.56f
                if (key == Looks.OVER) {
                    // ぼかし背景・大きなジャケット・手前の半透明パネル
                    val js = w * 0.62f
                    c.drawBitmap(Art.scene(0, 256, 0.1f), null, RectF((w - js) / 2, h * 0.06f, (w + js) / 2, h * 0.06f + js), p)
                    p.color = 0x99101418.toInt()
                    c.drawRoundRect(RectF(w * 0.1f, h * 0.56f, w * 0.9f, h * 0.94f), h * 0.06f, h * 0.06f, p)
                    p.color = Color.WHITE
                    c.drawRect(RectF(w * 0.18f, h * 0.66f, w * 0.6f, h * 0.7f), p)
                    c.drawCircle(w / 2, h * 0.82f, h * 0.06f, p)
                } else if (key == Looks.MIX) {
                    // ジャケットの後ろから半透明のレコードがのぞく
                    val jx = w * 0.5f - s * 0.74f
                    val rr = s * 0.47f
                    p.color = 0x96121114.toInt()
                    c.drawCircle(jx + s, h * 0.1f + s / 2, rr, p)
                    p.color = 0xD9FF8A5C.toInt()
                    c.drawCircle(jx + s, h * 0.1f + s / 2, rr * 0.36f, p)
                    c.drawBitmap(Art.scene(0, 256, 0.14f), null, RectF(jx, h * 0.1f, jx + s, h * 0.1f + s), p)
                } else {
                    c.drawBitmap(Art.scene(0, 256, 0.14f), null, RectF((w - s) / 2, h * 0.1f, (w + s) / 2, h * 0.1f + s), p)
                }
                p.color = 0x40FFFFFF
                r.set(w * 0.14f, h * 0.74f, w * 0.86f, h * 0.9f)
                c.drawRoundRect(r, h * 0.08f, h * 0.08f, p)
                p.color = Color.WHITE
                c.drawCircle(w / 2, h * 0.82f, h * 0.06f, p)
            } else {
                p.color = 0xFF17161A.toInt()
                c.drawRoundRect(r, pxf(12f), pxf(12f), p)
                val rr = h * 0.3f
                val cx = w / 2
                val cy = h * 0.4f
                p.color = 0xFF121114.toInt()
                c.drawCircle(cx, cy, rr, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = rr * 0.03f
                p.color = 0xFF26232B.toInt()
                c.drawCircle(cx, cy, rr * 0.85f, p)
                c.drawCircle(cx, cy, rr * 0.7f, p)
                p.style = Paint.Style.FILL
                p.color = 0xFFFF4F2E.toInt()
                c.drawCircle(cx, cy, rr * 0.36f, p)
                p.color = 0xFF3A3640.toInt()
                r.set(w * 0.14f, h * 0.8f, w * 0.86f, h * 0.82f)
                c.drawRect(r, p)
                p.color = 0xFFFF4F2E.toInt()
                r.set(w * 0.14f, h * 0.8f, w * 0.45f, h * 0.82f)
                c.drawRect(r, p)
                c.drawCircle(w / 2, h * 0.9f, h * 0.05f, p)
            }
        }
    }

    // ───────────────────────── 曲の読み込み

    private fun readPermission() =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun askPermissions() {
        val need = mutableListOf(readPermission())
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startLibrary() else requestPermissions(missing.toTypedArray(), 1)
    }

    // ───────────────────────── アプリの更新

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    private fun checkUpdate() {
        toast("新しい版を確認しています…")
        Thread {
            val latest = Updater.latestVersion()
            val now = Updater.installedVersion(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when {
                    latest == null -> toast("確認できませんでした。インターネットにつながっているか確かめてください")
                    latest <= now -> dialog().setTitle("最新版です").setMessage("いまの版（$now）が最新です。").setPositiveButton("OK", null).show()
                    else -> dialog().setTitle("新しい版があります")
                        .setMessage("いまの版：$now\n新しい版：$latest\n\nダウンロードしてインストールしますか？プレイリストや設定はそのまま残ります。")
                        .setPositiveButton("更新する") { _, _ -> startUpdate() }
                        .setNegativeButton("あとで", null)
                        .show()
                }
            }
        }.start()
    }

    private fun startUpdate() {
        // このアプリからのインストールが許可されていなければ、先に設定画面へ
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            dialog().setTitle("インストールの許可が必要です")
                .setMessage("次の画面で「この提供元のアプリを許可」をオンにして、戻ってからもう一度「更新を確認」を押してください。最初の1回だけです。")
                .setPositiveButton("設定を開く") { _, _ ->
                    try {
                        startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        toast("設定画面を開けませんでした")
                    }
                }
                .setNegativeButton("キャンセル", null)
                .show()
            return
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val label = tv(14f, Color.WHITE).apply { text = "ダウンロードしています…" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24f), px(16f), px(24f), px(8f))
            addView(label)
            addView(bar, lin(MATCH, WRAP).apply { topMargin = px(12f) })
        }
        val d = dialog().setTitle("更新").setView(box).setCancelable(false).show()
        Thread {
            val f = Updater.download(this) { p ->
                runOnUiThread {
                    if (p >= 0) {
                        bar.isIndeterminate = false
                        bar.progress = p
                        label.text = "ダウンロードしています… $p%"
                    }
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                d.dismiss()
                if (f == null) {
                    toast("ダウンロードできませんでした。もう一度お試しください")
                } else {
                    try {
                        Updater.install(this, f)
                    } catch (e: Exception) {
                        toast("インストール画面を開けませんでした")
                    }
                }
            }
        }.start()
    }

    // ───────────────────────── プレイリストの書き出し・読み込み

    private fun backupDialog() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("プレイリストのバックアップ")
            .setItems(arrayOf("すべて書き出す（保存するフォルダを選ぶ）", "読み込む（.m3u / .m3u8 を選ぶ）")) { _, which ->
                try {
                    if (which == 0) {
                        if (lists.isEmpty()) {
                            toast("書き出すプレイリストがありません")
                            return@setItems
                        }
                        @Suppress("DEPRECATION")
                        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_EXPORT)
                    } else {
                        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        }
                        @Suppress("DEPRECATION")
                        startActivityForResult(i, REQ_IMPORT)
                    }
                } catch (e: Exception) {
                    toast("ファイルを選ぶ画面を開けませんでした")
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_EXPORT -> {
                val tree = data.data ?: return
                val snapshot = lists.toList()
                Thread {
                    val n = PlaylistIO.exportAll(this, tree, snapshot) { songsOf(it) }
                    runOnUiThread { toast(if (n > 0) "${n}件のプレイリストを書き出しました" else "書き出せませんでした") }
                }.start()
            }
            REQ_IMPORT -> {
                val uris = ArrayList<android.net.Uri>()
                data.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris += cd.getItemAt(k).uri }
                if (uris.isEmpty()) data.data?.let { uris += it }
                val all = songs
                Thread {
                    val got = uris.mapNotNull { PlaylistIO.read(this, it, all) }
                    runOnUiThread { addImported(got) }
                }.start()
            }
        }
    }

    private fun addImported(got: List<PlaylistIO.Imported>) {
        if (got.isEmpty()) {
            toast("読み込めませんでした")
            return
        }
        var missing = 0
        for (im in got) {
            var name = im.name
            var k = 2
            while (lists.any { it.name == name }) name = "${im.name} ($k)".also { k++ }
            val np = Playlist(PlaylistStore.nextId(lists), name, im.songs.distinctBy { it.id }.map { Entry(it.id, it.key) }.toMutableList())
            lists.add(np)
            missing += im.missing
        }
        savePlaylists()
        toast("${got.size}件読み込みました" + if (missing > 0) "（見つからない曲 ${missing}曲）" else "")
        if (tab == Tab.LISTS) {
            ls = LS.HOME
            showTab(Tab.LISTS)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startLibrary()
    }

    private fun startLibrary() {
        if (checkSelfPermission(readPermission()) != PackageManager.PERMISSION_GRANTED) {
            libraryMessage = "曲を読み込むには、音楽へのアクセスを許可してください（設定 → アプリ → BGプレーヤー → 権限）"
            if (tab != Tab.NOW) showTab(tab)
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
                if (isDestroyed) return@runOnUiThread
                songs = s
                byId = s.associateBy { it.id }
                byKey = s.associateBy { it.key }
                var changed = false
                for (p in lists) if (PlaylistStore.relink(p, byId, byKey)) changed = true
                if (changed) savePlaylists()
                libraryMessage = if (s.isEmpty()) "「Music」フォルダに曲を入れると、ここに自動で表示されます" else ""
                if (tab != Tab.NOW) showTab(tab) else refresh()
            }
        }.start()
    }

    // ───────────────────────── 再生状態に合わせて画面を更新

    override fun refresh() {
        val c = controller
        refreshNow(c)
        refreshMini(c)
        updateArt(c)
        val id = c?.currentMediaItem?.mediaId
        if (id != lastMediaId) {
            lastMediaId = id
            listAdapter?.notifyDataSetChanged()
        }
        onTick()
    }

    override fun onTick() {
        val c = controller ?: return
        val dur = c.duration
        val pos = c.currentPosition
        val frac = if (dur > 0) pos.toFloat() / dur else 0f
        if (!dragging) {
            seek?.progress = (frac * 1000).toInt()
            tCur?.text = fmtMs(pos)
        }
        tDur?.text = fmtMs(dur)
        turntable?.progress = frac
        if (miniBox.visibility == View.VISIBLE) miniBar.progress = (frac * 1000).toInt()
    }

    override fun onDestroy() {
        if (observing) contentResolver.unregisterContentObserver(observer)
        main.removeCallbacks(reloadTask)
        main.removeCallbacks(disarm)
        main.removeCallbacks(hideBar)
        super.onDestroy()
    }

    companion object {
        private const val NORMAL = 0
        private const val PICK = 1
        private const val DETAIL = 2
        private const val REQ_EXPORT = 10
        private const val REQ_IMPORT = 11
    }
}
