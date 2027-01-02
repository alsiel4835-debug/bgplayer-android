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
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import android.widget.HorizontalScrollView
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

open class MainActivity : ControllerActivity(), HomeHost {
    /** ロック画面の上に出す版（LockPlayerActivity）かどうか。分割の再生中画面だけを出し、ほかの画面には移れない */
    protected open val lockMode: Boolean get() = false
    /** ロック画面版の「^」：ロックを解除して閉じる */
    protected open fun leaveLock() {}
    /** ロック画面版で「タイマーを表示する」がオフのとき：タイマーを出さず、ボタンは曲だけを動かす */
    private val musicOnly get() = lockMode && !Prefs.timerOn(this)
    /** 再生ボタンと絵が曲だけを動かすか（タイマーを使わないとき、または開発用の「別々に動く」） */
    private val playsMusicOnly get() = musicOnly || Lab.separate(this)
    private fun linkRunning(): Boolean {
        Pomodoro.load(this)
        return if (playsMusicOnly) controller?.isPlaying == true else Pomodoro.running
    }
    private fun nowStyle() = if (lockMode) "split" else Prefs.comboStyle(this)

    private enum class Tab(val label: String, val icon: Icon) {
        NOW("再生中", Icon.NOTE), HOME("ホーム", Icon.HOME), SONGS("曲", Icon.LIST), TIMER("タイマー", Icon.TIMER), SETTINGS("設定", Icon.GEAR)
    }

    private enum class LS { HOME, DETAIL, PICK }

    private lateinit var ui: Colors // いまの画面の色。楽譜の背景の案を出している間だけ、その案の色になる
    private lateinit var baseUi: Colors // デザインで決まる、もとの色
    private lateinit var skinBack: SkinBack
    private lateinit var skinStrip: LinearLayout
    private var skin = Skins.NONE
    private var skinSrc: Bitmap? = null // 色をとったジャケット
    private var skinRings: List<View> = emptyList()
    private var skinArc: ArcStage? = null
    private var trying = false // 楽譜の背景の案を見比べている最中（上に帯を出す）
    private var labFold = "" // 開発用で、開いている項目
    private var hushParts: List<View> = emptyList()
    private var hushed = false
    private var hushWoke = false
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
    private var wholeBox: SquareBox? = null // ジャケットを切らずに、元の比率のまま出す枠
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
    private var nowTimer: View? = null
    private var nowTimerIcon: ImageView? = null
    private var nowTimerText: TextView? = null
    private var nowTimerBtn: ImageView? = null

    // 一覧タブの部品
    private var listAdapter: BaseAdapter? = null
    private var pickConfirm: TextView? = null
    private var delBtn: TextView? = null
    private var detailEntries: List<Pair<Entry, Song>> = emptyList()

    // タイマータブの部品
    private var tsSettings = false
    private var timerOn = true // 設定「タイマーを表示する」
    private val home = HomePage(this, this)
    private var songsMode = 0 // 曲タブ：0＝曲の一覧、1＝プレイリスト
    private var comboBar: ProgressBar? = null
    // タイマーと曲をひとつの絵にまとめた再生中画面（融合デザイン）の部品
    private var fuseView: FuseView? = null
    private var fuseInfo: TextView? = null
    private var fuseBtn: TextView? = null
    private var fuseTimerTxt: TextView? = null
    private var fuseSongTxt: TextView? = null
    private var fuseSeed: String? = null
    /** タイマーと曲を連動して動かすボタン（タイマー表示オンの再生中画面） */
    private var linkBtn: ImageView? = null
    private var linkShown: Boolean? = null
    private var linkIcon = 0
    private var fuseTimerBar: ProgressBar? = null
    private var tapeKeyViews: List<TextView> = emptyList()
    private var tapeKeysShown: Boolean? = null
    // 分割（ウォークマンII風）の部品。色を「ジャケットに合わせる」ときは曲が変わるたびに塗り直す
    private var splitAuto = false
    private var splitCard: View? = null
    private var splitPills: List<Pair<ImageView, Icon>> = emptyList()
    private var splitTicks: List<View> = emptyList()
    private var splitInk = Color.WHITE
    private var splitLit = -1
    private var lastTint: Tint? = null
    private var lastTintKey = Int.MIN_VALUE + 1
    // 時計・電池などが出たままになったときに隠し直すため
    private var barsSince = 0L
    // 画面の端（切り欠きの横）まで使っているか
    private var edgeOn = false
    private var overlayAsked = false
    // 画面を消さない・明るさ
    private var keepShown: Boolean? = null
    private var screenTicks = 0
    private var charging = false
    // 横向きのカセット：ふだんは操作を隠しておく
    private var tapeBare = true
    private var tapeParts: List<View> = emptyList()
    private val tapeHide = Runnable { showTapeControls(false) }
    private var tmMM: TextView? = null
    private var tmSS: TextView? = null
    private var tmDigits: View? = null
    private var tmCards: List<View> = emptyList()
    private var tmColon: List<View> = emptyList()
    private var tmTicks: List<View> = emptyList()
    private var tmInfo: TextView? = null
    private var tmCycle: TextView? = null
    private var tmModes: List<TextView> = emptyList()
    private var tmBtn: TextView? = null
    private var tmNote: ImageView? = null
    private var tmSong: TextView? = null
    private var tmMusic: TextView? = null
    private var tmToday: TextView? = null

    private var lastMediaId: String? = null
    private var shownPlaying: Boolean? = null
    private var miniPlaying: Boolean? = null
    private var artKey = Int.MIN_VALUE
    private var art: Bitmap? = null
    private var artSeed = ""
    private var shownPic: Scenery? = null
    private var jacketColor: Int? = null
    private var jacketColorKey: Int? = null
    private var labOpen = false
    private var labScroll = 0
    private var scoreOpen = false // 設定の中の「楽譜の形・動き・色」を開いているか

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
        applyRotate()
        val look = Prefs.look(this)
        mix = look == Looks.MIX
        over = look == Looks.OVER
        ui = if (look == Looks.JACKET || mix || over) Looks.jacket else if (look == Looks.SCORE || look == Looks.ORBIT) Looks.score else Looks.record
        baseUi = ui
        timerOn = Prefs.timerOn(this) || lockMode
        savedInstanceState?.let { s ->
            tab = Tab.values().firstOrNull { it.name == s.getString("tab") } ?: Tab.NOW
            songsMode = s.getInt("songsMode", 0)
            s.getStringArrayList("home")?.let { home.stack.addAll(it) }
            if (tab == Tab.HOME && !Prefs.homeTab(this)) tab = Tab.NOW
            labOpen = s.getBoolean("lab", false)
            scoreOpen = s.getBoolean("score", false)
            trying = s.getBoolean("trying", false)
            ls = LS.values().firstOrNull { it.name == s.getString("ls") } ?: LS.HOME
            curListId = s.getLong("list", -1L)
            query = s.getString("q", "") ?: ""
        }
        if (intent?.getStringExtra("tab") == "TIMER") tab = Tab.TIMER
        if ((tab == Tab.TIMER && !timerOn) || lockMode) tab = Tab.NOW
        lists = PlaylistStore.load(this)
        land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        buildShell()
        showTab(tab)
        if (!lockMode) {
            // ホーム画面として開いた画面と、アイコンから開いた画面が二重に残らないようにする
            current?.get()?.let { if (it !== this && !it.isDestroyed) it.finish() }
            current = java.lang.ref.WeakReference(this)
            askPermissions()
        }
    }

    /** 画面の向き：設定がオンなら、スマホの回転ロックに関係なくセンサーに合わせる。オフならスマホの設定のまま */
    private fun applyRotate() {
        requestedOrientation = if (Prefs.freeRotate(this)) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra("tab") == "TIMER" && timerOn) {
            tsSettings = false
            showTab(Tab.TIMER)
        } else if (intent.hasCategory(Intent.CATEGORY_HOME) && !lockMode && tab != Tab.NOW) {
            showTab(Tab.NOW) // ホームボタンを押したら、再生中の画面に戻る
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
        outState.putString("ls", ls.name)
        outState.putLong("list", curListId)
        outState.putString("q", query)
        outState.putInt("songsMode", songsMode)
        outState.putStringArrayList("home", home.stack)
        outState.putBoolean("lab", labOpen)
        outState.putBoolean("score", scoreOpen)
        outState.putBoolean("trying", trying)
    }

    override fun onStart() {
        super.onStart()
        turntable?.active = true
        fuseView?.active = true
    }

    override fun onStop() {
        turntable?.active = false
        fuseView?.active = false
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
        skinBack = SkinBack(this).apply { visibility = View.GONE }
        root.addView(skinBack, FrameLayout.LayoutParams(MATCH, MATCH))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        skinStrip = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
        col.addView(skinStrip, lin(MATCH, px(50f)))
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
                contentDescription = if (lockMode) "ロックを解除して閉じる" else "メニュー（再生中・曲・プレイリスト・設定）を表示"
                elevation = pxf(6f)
                setOnClickListener { if (lockMode) leaveLock() else setBarShown(tabBar.visibility != View.VISIBLE) }
            }
            handle = h
            root.addView(h, FrameLayout.LayoutParams(px(56f), px(44f), Gravity.BOTTOM or Gravity.START).apply {
                setMargins(px(10f), 0, 0, px(8f))
            })
        } else {
            if (lockMode) {
                // ロック画面版（縦）：タブの代わりに「ロックを解除」だけを置く
                col.addView(tv(13f, ui.mute, bold = true).apply {
                    text = "^  ロックを解除"
                    gravity = Gravity.CENTER
                    background = pressable(null, pxf(14f))
                    setOnClickListener { leaveLock() }
                }, lin(MATCH, px(48f)))
            } else col.addView(tabBar, lin(MATCH, px(62f)))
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
        val h = handle
        if (on) {
            tabBar.visibility = View.VISIBLE
            tabBar.translationY = off
            tabBar.animate().translationY(0f).setDuration(180).start()
            // ボタンはタブのすぐ上に移って「⌄」に変わり、押すとしまえる
            h?.animate()?.translationY(-off)?.setDuration(180)?.start()
            h?.setImageDrawable(IconDrawable(Icon.DOWN, ui.ink))
            h?.contentDescription = "メニューをしまう"
            main.postDelayed(hideBar, 5000)
        } else {
            if (tabBar.visibility != View.VISIBLE) return
            tabBar.animate().translationY(off).setDuration(180).withEndAction {
                tabBar.visibility = View.GONE
            }.start()
            h?.animate()?.translationY(0f)?.setDuration(180)?.start()
            h?.setImageDrawable(IconDrawable(Icon.UP, ui.ink))
            h?.contentDescription = "メニュー（再生中・曲・プレイリスト・タイマー・設定）を表示"
        }
    }

    /** 横向きの「^」ボタンの見た目：分割の再生中画面では、板の上に重ねる半透明（すりガラス風） */
    private fun styleHandle() {
        val h = handle ?: return
        val glass = tab == Tab.NOW && timerOn && land && nowStyle() == "split"
        h.background = if (glass) pressable(roundRect(0x38FFFFFF, pxf(14f), px(1f), 0x66FFFFFF), pxf(14f))
        else pressable(roundRect(if (skin != Skins.NONE) ui.surface else if (ui.jacket) 0x66000000 else 0xE624222A.toInt(), pxf(14f)), pxf(14f))
        h.elevation = if (glass) pxf(16f) else pxf(6f)
        h.setImageDrawable(IconDrawable(if (tabBar.visibility == View.VISIBLE) Icon.DOWN else Icon.UP, if (glass) Color.WHITE else ui.ink))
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
        for (t in Tab.values().filter { (it != Tab.TIMER || timerOn) && (it != Tab.HOME || Prefs.homeTab(this)) }) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressable(null, pxf(16f))
                contentDescription = t.label
                setOnClickListener {
                    if (t == Tab.SONGS && tab == Tab.SONGS) ls = LS.HOME
                    if (t == Tab.HOME && tab == Tab.HOME) home.stack.clear()
                    labOpen = false
                    scoreOpen = false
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
            icon.setImageDrawable(IconDrawable(t.icon, color, skin != Skins.NONE))
            label.setTextColor(color)
            label.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun showTab(t: Tab) {
        tab = t
        clearRefs()
        body.removeAllViews()
        enterSkin(t)
        val v = when (t) {
            Tab.NOW -> if (timerOn) buildCombo() else buildNow()
            Tab.HOME -> home.build(ui, land).also { overBg = home.back; listAdapter = home.adapter }
            Tab.SONGS -> if (songsMode == 1) buildLists() else buildSongs()
            Tab.TIMER -> buildTimer()
            Tab.SETTINGS -> if (labOpen) buildLab() else if (scoreOpen) buildScoreSettings() else buildSettings()
        }
        body.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        applyEdge()
        styleHandle()
        updateTabBar()
        shownPlaying = null
        miniPlaying = null
        refresh()
    }

    private fun clearRefs() {
        turntable = null; jacketArt = null; wholeBox = null; overBg = null; nowTitle = null; nowArtist = null; nowPos = null; nowChip = null
        seek = null; tCur = null; tDur = null; playBtn = null; shufBtn = null; repBtn = null
        nextRow = null; nextTitle = null; nextLen = null
        nowTimer = null; nowTimerIcon = null; nowTimerText = null; nowTimerBtn = null
        listAdapter = null; pickConfirm = null; delBtn = null
        tmMM = null; tmSS = null; tmDigits = null; tmCards = emptyList(); tmColon = emptyList(); tmTicks = emptyList()
        comboBar = null
        fuseView = null; fuseInfo = null; fuseBtn = null; fuseTimerTxt = null; fuseSongTxt = null; fuseSeed = null
        linkBtn = null; linkShown = null; fuseTimerBar = null; tapeKeyViews = emptyList(); tapeKeysShown = null
        splitAuto = false; splitCard = null; splitPills = emptyList(); splitTicks = emptyList(); splitLit = -1
        main.removeCallbacks(tapeHide); tapeParts = emptyList(); tapeBare = true
        tmInfo = null; tmCycle = null; tmModes = emptyList(); tmBtn = null; tmNote = null; tmSong = null; tmMusic = null; tmToday = null
        main.removeCallbacks(disarm)
        delArmed = false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab == Tab.TIMER && tsSettings) {
            tsSettings = false
            showTab(Tab.TIMER)
            return
        }
        if (tab == Tab.SONGS && songsMode == 1 && ls != LS.HOME) {
            ls = if (ls == LS.PICK && findList(curListId) != null) LS.DETAIL else LS.HOME
            showLists()
            return
        }
        if (tab == Tab.HOME && home.goBack()) return
        if (tab == Tab.SETTINGS && scoreOpen) {
            scoreOpen = false
            showTab(Tab.SETTINGS)
            return
        }
        if (tab == Tab.SETTINGS && labOpen) {
            labOpen = false
            showTab(Tab.SETTINGS)
            return
        }
        if (tab != Tab.NOW) {
            showTab(Tab.NOW)
            return
        }
        if (trying) {
            trying = false
            showTab(Tab.NOW)
            return
        }
        if (!lockMode && HomeMode.isDefault(this)) return // ホーム画面のときは、戻る操作で閉じない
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

    /**
     * 再生中の絵の操作：左へ動かすと次の曲、右へ動かすと前の曲（動きは TrackSwipe）。長押しで、いまの曲をプレイリストに入れる。
     * タップ（開始・一時停止など）は、もとの動きのまま。
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun swipeTracks(v: View) {
        v.isClickable = true
        if (!lockMode) v.setOnLongClickListener { addCurrentToList(); true }
        v.setOnTouchListener(TrackSwipe(v, { dir -> nearPage(v, dir) }, { (controller?.mediaItemCount ?: 0) > 0 }) { dir ->
            // 横に並べていた絵を、そのまま本物の絵にしてから曲を送る（差し替えが見えないように）
            val s = nearSong(dir)
            val near = s?.let { nearArt[it.id] }
            if (s != null && near != null && shownPic == null) {
                art = near.bmp
                artSeed = s.title
                applyArtToViews()
            }
            if (dir > 0) skipNext() else skipPrevSong()
        })
    }

    /** となりの曲のジャケット（bmp が null なら、画像のない曲） */
    private class Near(val bmp: Bitmap?)

    private val nearArt = object : LinkedHashMap<Long, Near>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Near>?) = size > 4
    }
    private val nearLoading = HashSet<Long>()

    /** dir が 1 なら次の曲、-1 なら前の曲（並びの端では反対の端へ。skipNext・skipPrevSong と同じ） */
    private fun nearSong(dir: Int): Song? {
        val c = controller ?: return null
        if (c.mediaItemCount == 0) return null
        var i = if (dir > 0) c.nextMediaItemIndex else c.previousMediaItemIndex
        if (i < 0) i = c.currentTimeline.let {
            if (dir > 0) it.getFirstWindowIndex(c.shuffleModeEnabled) else it.getLastWindowIndex(c.shuffleModeEnabled)
        }
        if (i !in 0 until c.mediaItemCount) return null
        return c.getMediaItemAt(i).mediaId.toLongOrNull()?.let { byId[it] }
    }

    /** 前後の曲のジャケットを先に読み込んでおく（動かし始めたときに、すぐ横に並べられるように） */
    private fun preloadNear() {
        if (tab != Tab.NOW || currentPic() != null) return
        currentMediaId()?.toLongOrNull()?.let { nearArt[it] } // いまの曲の分は残しておく
        for (dir in listOf(1, -1)) {
            val s = nearSong(dir) ?: continue
            if (nearArt[s.id] != null || !nearLoading.add(s.id)) continue
            Art.embedded(this, s, 600) { b ->
                nearLoading.remove(s.id)
                if (!isDestroyed) nearArt[s.id] = Near(b)
            }
        }
    }

    /** となりの曲の絵。v（いまの絵）と同じ形で、同じ場所に重ねて置いたもの。まだ読み込めていなければ null */
    private fun nearPage(v: View, dir: Int): View? {
        val s = nearSong(dir) ?: return null
        if (v.width == 0 || v.height == 0) return null
        val fixed = shownPic != null // 風景を出しているときは、となりも同じ絵
        val bmp = if (fixed) art else (nearArt[s.id] ?: return null).bmp
        val scene by lazy { Art.scene(sceneIndex(s.title), 600) }
        val page = ImageView(this)
        var l = v.left
        var t = v.top
        var w = v.width
        var h = v.height
        if (v is ImageView) {
            // 四角く出す所は、横長の絵も正方形に広げたもの（切らずに出す画面では元の比率）
            val b = (bmp ?: scene).let { if (wholeBox != null) it else Jacket.square(this, it) }
            page.setImageBitmap(b)
            page.scaleType = ImageView.ScaleType.CENTER_CROP
            page.outlineProvider = v.outlineProvider
            page.clipToOutline = v.clipToOutline
            page.elevation = v.elevation
            val box = wholeBox
            if (box != null && box === v.parent) {
                // 切らずに出す画面：となりの曲の縦横比で、同じ枠の真ん中に
                val r = b.width.toFloat() / b.height
                w = minOf(box.width.toFloat(), box.height * r).toInt().coerceAtLeast(1)
                h = minOf(box.height.toFloat(), box.width / r).toInt().coerceAtLeast(1)
                l = (box.width - w) / 2
                t = (box.height - h) / 2
            }
        } else {
            // レコードやカセットなど：絵だけ差し替えて一度描き、写しを取る
            val shot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(shot)
            when (v) {
                is TurntableView -> {
                    val a0 = v.art
                    val f0 = v.fallback
                    v.art = bmp
                    if (f0 != null) v.fallback = scene
                    v.draw(canvas)
                    v.art = a0
                    v.fallback = f0
                }
                is FuseView -> {
                    val a0 = v.art
                    val f0 = v.fallback
                    val t0 = v.title
                    v.art = bmp
                    v.fallback = if (bmp == null) scene else null
                    v.title = s.title
                    v.draw(canvas)
                    v.art = a0
                    v.fallback = f0
                    v.title = t0
                }
                else -> v.draw(canvas)
            }
            page.setImageBitmap(shot)
        }
        page.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        page.layout(l, t, l + w, t + h)
        return page
    }

    /** いま流れている曲を、プレイリストに入れる */
    private fun addCurrentToList() {
        val s = currentMediaId()?.toLongOrNull()?.let { byId[it] }
        if (s == null) toast("曲を流しているときに使えます") else addToListDialog(s)
    }

    private fun buildNow(): View {
        if (skin != Skins.NONE) return buildSkin()
        if (over) return buildOverNow()
        if (Prefs.look(this) == Looks.SCORE) return buildScoreNow()
        if (land && !ui.jacket) {
            // レコード版・横向き：左半分に曲名と操作、右半分は大きなレコードで埋める（上下と右ははみ出す）
            val tt = TurntableView(this, ui.accent, bleed = true).also { turntable = it; swipeTracks(it) }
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
        swipeTracks(artView)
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

    // ───────────────────────── 楽譜の背景と操作（開発用で見比べている案。ScoreSkin.kt）

    /** t の画面に出す案。楽譜を出していないとき・ロック画面版・「今のまま」なら空 */
    private fun skinFor(t: Tab): String {
        if (t != Tab.NOW || lockMode) return Skins.NONE
        if (ScoreOpts.orbit(this)) return Skins.ARC
        if (!scoreShown()) return Skins.NONE
        return Lab.SKIN.get(this)
    }

    /** 再生中の画面に楽譜を出す設定か */
    private fun scoreShown() = if (timerOn) nowStyle() == "score" else Prefs.look(this) == Looks.SCORE

    private fun skinArt(): Bitmap = art ?: Art.scene(sceneIndex(artSeed), 600)

    /** 画面を組み立てる前に、色と背景とタブを、いまの案に合わせる */
    private fun enterSkin(t: Tab) {
        main.removeCallbacks(hushHide)
        hushParts = emptyList()
        hushed = false
        skinRings = emptyList()
        skinArc = null
        skin = skinFor(t)
        skinSrc = null
        val on = skin != Skins.NONE
        skinBack.visibility = if (on) View.VISIBLE else View.GONE
        ui = baseUi
        if (on) {
            skinSrc = skinArt()
            ui = Skins.colors(skin, skinArt())
            skinBack.show(skin, ui)
        }
        tabBar.animate().cancel()
        tabBar.alpha = 1f
        handle?.alpha = 1f
        handle?.visibility = View.VISIBLE
        if (!land && !lockMode) tabBar.visibility = if (skin == Skins.BIG) View.GONE else View.VISIBLE
        tabBar.background = when {
            on -> if (land) roundRect(ui.bg, 0f, px(1f), ui.line) else null
            land -> roundRect(if (ui.jacket) 0xF2121418.toInt() else ui.bg, 0f, px(1f), ui.line)
            ui.jacket -> null
            else -> roundRect(ui.bg, 0f, px(1f), ui.line)
        }
        paintBars()
        buildSkinStrip(t)
    }

    private fun paintBars() {
        setBars(if (skin == Skins.NONE && ui.jacket) glow?.bgNow() ?: ui.bg else ui.bg)
        val light = skin == Skins.PAPER
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    /** ジャケットが変わったら、色をとり直す */
    private fun retintSkin() {
        if (skin == Skins.NONE) return
        val a = skinArt()
        if (a === skinSrc) return
        skinSrc = a
        ui = Skins.colors(skin, a)
        skinBack.show(skin, ui)
        paintBars()
        (seek as? SkinSeek)?.let { it.played = ui.accent; it.rest = ui.track }
        for (v in skinRings) v.background = skinRing()
        skinArc?.line = ScoreColors.mix(ui.bg, ui.accent, .4f)
        (fuseView?.parent as? OffStage)?.let { st -> st.findViewWithTag<View>("fade")?.background = skinFade() }
        updateTabBar()
        shownPlaying = null
        linkShown = null
        refreshNow(controller)
        refreshLink()
    }

    private fun skinRing() = pressableOval(android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setStroke(px(1.5f), ui.accent)
    })

    /** 絵の上に文字を重ねる所の、下へ向かって濃くなる影 */
    private fun skinFade() = android.graphics.drawable.GradientDrawable(
        if (land) android.graphics.drawable.GradientDrawable.Orientation.RIGHT_LEFT else android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(ColorUtils.setAlphaComponent(ui.bg, 0), ColorUtils.setAlphaComponent(ui.bg, 0xD0), ui.bg)
    )

    /** 見比べているときだけ出す帯：左右で案を送り、「決定」で閉じる */
    private fun buildSkinStrip(t: Tab) {
        skinStrip.removeAllViews()
        val show = trying && t == Tab.NOW && !lockMode && scoreShown()
        skinStrip.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val all = Lab.SKIN.options
        val i = all.indexOfFirst { it.value == Lab.SKIN.get(this) }.coerceAtLeast(0)
        fun go(d: Int) {
            Lab.SKIN.set(this, all[(i + d + all.size) % all.size].value)
            showTab(Tab.NOW)
        }
        skinStrip.addView(iconBtn(Icon.BACK, ui.ink, 48f, 14f, "前の案") { go(-1) })
        skinStrip.addView(tv(14f, ui.ink, bold = true).apply {
            text = if (i == 0) all[0].label else "$i/${all.size - 1}　${all[i].label}"
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, lin(0, WRAP, 1f))
        skinStrip.addView(iconBtn(Icon.BACK, ui.ink, 48f, 14f, "次の案") { go(1) }.apply { rotation = 180f })
        skinStrip.addView(tv(14f, ui.ink, bold = true).apply {
            text = "決定"
            gravity = Gravity.CENTER
            setPadding(px(16f), 0, px(16f), 0)
            background = pressable(roundRect(0, pxf(18f), px(1f), ui.mute), pxf(18f))
            contentDescription = "この案に決めて、見比べるのを終わる"
            setOnClickListener { trying = false; showTab(Tab.NOW) }
        }, lin(WRAP, px(36f)).apply { marginStart = px(4f); marginEnd = px(12f) })
    }

    /** 開発用の「楽譜の背景」から：楽譜の画面を出して、見比べを始める */
    private fun trySkins() {
        if (scoreShown()) {
            trying = true
            labOpen = false
            showTab(Tab.NOW)
            return
        }
        dialog().setTitle("楽譜の画面に切り替えますか？")
            .setMessage("背景の案は「楽譜」の画面で使います。いまの再生中の画面を、楽譜に切り替えて見比べます。元の画面には、設定からいつでも戻せます。")
            .setPositiveButton("切り替える") { _, _ ->
                trying = true
                labOpen = false
                if (timerOn) { Prefs.setComboStyle(this, "score"); showTab(Tab.NOW) }
                else { Prefs.setLook(this, Looks.SCORE); tab = Tab.NOW; recreate() }
            }
            .setNegativeButton("やめる", null).show()
    }

    // ── 7 消える操作盤

    private val hushHide = Runnable { showHush(false) }

    private fun showHush(on: Boolean) {
        if (skin != Skins.HUSH) return
        if (!on && getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return
        if (!on && dragging) { main.postDelayed(hushHide, 2000); return }
        hushed = !on
        for (v in hushParts + listOfNotNull(if (land) handle else tabBar)) {
            v.animate().cancel()
            if (on) v.visibility = View.VISIBLE
            v.animate().alpha(if (on) 1f else 0f).setDuration(if (on) 180 else 500)
                .withEndAction { if (!on) v.visibility = View.INVISIBLE }.start()
        }
        main.removeCallbacks(hushHide)
        if (on) main.postDelayed(hushHide, 5000)
    }

    /** 画面のどこに触っても、消えていた操作を出す。消えている間の最初のタップは、出すだけにする */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (skin == Skins.HUSH && ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            hushWoke = hushed
            // 触った所にあるボタンを押したことにならないよう、少しあとで出す
            if (hushed) main.post { showHush(true) } else showHush(true)
        }
        return super.dispatchTouchEvent(ev)
    }

    // ── 部品

    private fun skinText(size: Float, light: Boolean, center: Boolean, color: Int) = tv(size, color).apply {
        if (light) typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = if (center) Gravity.CENTER else Gravity.START
    }

    private fun skinNames(size: Float, center: Boolean, light: Boolean = true, plus: Boolean = false): View {
        val t = skinText(size, light, center, ui.ink).also { nowTitle = it }
        val a = skinText(13.5f, false, center, ui.mute).also { nowArtist = it }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(t, lin(MATCH, WRAP))
            addView(a, lin(MATCH, WRAP).apply { topMargin = px(2f) })
        }
        if (!plus) return col
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(col, lin(0, WRAP, 1f))
            addView(skinPlus())
        }
    }

    private fun skinPlus() = iconBtn(Icon.PLUS, ui.ink, 48f, 13f, "いまの曲をプレイリストに追加") { addCurrentToList() }.apply {
        setImageDrawable(IconDrawable(Icon.PLUS, ui.ink, true))
    }

    private fun skinSeek(style: Int, heightDp: Float): SkinSeek = SkinSeek(this, style).apply {
        max = 1000
        played = ui.accent
        rest = ui.track
        background = null
        setPadding(if (style == SkinSeek.DUNE) 0 else px(6f), 0, if (style == SkinSeek.DUNE) 0 else px(6f), 0)
        contentDescription = "再生位置"
        setOnSeekBarChangeListener(seekMoves)
        layoutParams = lin(MATCH, px(heightDp))
        seek = this
    }

    private val seekMoves = object : SeekBar.OnSeekBarChangeListener {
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
    }

    /** 今の位置と曲の長さ。設定で秒数を消しているときは出さない */
    private fun skinTimes(to: LinearLayout) {
        if (!Prefs.seekTimes(this)) return
        to.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(6f), 0, px(6f), 0)
            tCur = tv(12f, ui.mute).also { addView(it, lin(0, WRAP, 1f)) }
            tDur = tv(12f, ui.mute).also { addView(it) }
        }, lin(MATCH, WRAP))
    }

    /** シャッフル・前・再生・次・リピート。タイマー表示がオンなら、再生はタイマーと曲をいっしょに動かす */
    private fun skinKeys(ring: Boolean, big: Float = if (land) 58f else 64f): List<View> {
        shufBtn = iconBtn(Icon.SHUFFLE, ui.mute, 48f, 13f, "シャッフル") { toggleShuffle() }
        repBtn = iconBtn(Icon.REPEAT, ui.mute, 48f, 13f, "リピート") { nextRepeat() }
        val play = iconBtn(Icon.PLAY, ui.onAccent, big, big * .28f, "再生") { if (timerOn) linkToggle() else togglePlay() }
        play.setImageDrawable(IconDrawable(Icon.PLAY, ui.onAccent, true))
        if (ring) { play.background = skinRing(); skinRings = listOf(play) }
        if (timerOn) { linkBtn = play; linkIcon = ui.onAccent } else playBtn = play
        fun thin(i: Icon, d: String, f: () -> Unit) = iconBtn(i, ui.ink, 48f, 12f, d, f).apply { setImageDrawable(IconDrawable(i, ui.ink, true)) }
        return listOf(shufBtn!!, thin(Icon.PREV, "前の曲") { skipPrev() }, play, thin(Icon.NEXT, "次の曲") { skipNext() }, repBtn!!)
    }

    private fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }

    private fun nextRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    /** ボタンを横一列に、同じ間かくで並べる */
    private fun skinRow(keys: List<View>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (k in keys) addView(FrameLayout(this@MainActivity).apply {
            addView(k, FrameLayout.LayoutParams(k.layoutParams.width, k.layoutParams.height, Gravity.CENTER))
        }, lin(0, WRAP, if (k === playBtn || k === linkBtn) 1.5f else 1f))
    }

    /** 上の段：タイマーの残りと、リセット・次へ（タイマー表示がオンのときだけ） */
    private fun skinTimer(): LinearLayout? {
        if (!timerOn) return null
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            fuseInfo = tv(13.5f, ui.mute, bold = true).apply {
                minHeight = px(44f)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = pressable(null, pxf(12f))
                timeTap(this)
            }
            addView(fuseInfo, lin(0, WRAP, 1f))
            addView(iconBtn(Icon.REPEAT, ui.mute, 44f, 12f, "タイマーをリセット") { timerReset() })
            addView(iconBtn(Icon.NEXT, ui.mute, 44f, 13f, "次の時間へ進む") { timerSkip() }.apply { setImageDrawable(IconDrawable(Icon.NEXT, ui.mute, true)) })
        }
    }

    // ── 組み立て

    /** 楽譜の画面を、選んだ案の形に並べる */
    private fun buildSkin(): View {
        val pic = ScoreView(this).apply {
            ringTimer = timerOn
            light = skin == Skins.PAPER
            contentDescription = if (timerOn) "タイマーの残り時間と今の曲。タップでタイマーと曲を開始・一時停止" else "楽譜の絵。タップで再生・一時停止"
            setOnClickListener { if (!(skin == Skins.HUSH && hushWoke)) { if (timerOn) linkToggle() else togglePlay() } }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                // 余光の中心を、ジャケットの真ん中に合わせる
                v.post {
                    val a = IntArray(2); val b = IntArray(2)
                    v.getLocationInWindow(a); skinBack.getLocationInWindow(b)
                    skinBack.center(a[0] - b[0] - v.translationX + v.width / 2f, a[1] - b[1] + v.height / 2f)
                }
            }
        }
        swipeTracks(pic)
        fuseView = pic
        val v = when (skin) {
            Skins.ARC -> skinArcView(pic)
            Skins.GLASS -> skinGlassView(pic)
            Skins.BIG -> skinBigView(pic)
            Skins.DUNES -> skinDunesView(pic)
            Skins.HUSH -> skinHushView(pic)
            else -> skinPlainView(pic)
        }
        if (timerOn) refreshFuse()
        return v
    }

    /** 絵と、右上のすみの「＋」 */
    private fun skinStage(pic: View, plus: Boolean) = FrameLayout(this).apply {
        addView(pic, FrameLayout.LayoutParams(MATCH, MATCH))
        if (plus) addView(skinPlus(), FrameLayout.LayoutParams(px(48f), px(48f), Gravity.TOP or Gravity.END))
    }

    /** 縦は上に絵・下に info、横は左に絵・右に info。bar はタイマーの段 */
    private fun skinSplit(bar: View?, stage: View, info: LinearLayout, side: Float = 24f): View = LinearLayout(this).apply {
        info.orientation = LinearLayout.VERTICAL
        if (land) {
            orientation = LinearLayout.HORIZONTAL
            addView(stage, lin(0, MATCH, 1.1f).apply { setMargins(px(10f), px(6f), 0, px(6f)) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(14f), px(8f), px(22f), px(10f))
                if (bar != null) addView(bar, lin(MATCH, WRAP))
                addView(View(this@MainActivity), lin(MATCH, 0, 1f))
                addView(info, lin(MATCH, WRAP))
                addView(View(this@MainActivity), lin(MATCH, 0, 1f))
            }, lin(0, MATCH, 1f))
        } else {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(6f), 0, px(8f))
            if (bar != null) addView(bar, lin(MATCH, WRAP).apply { setMargins(px(side), 0, px(12f), 0) })
            addView(stage, lin(MATCH, 0, 1f).apply { setMargins(px(6f), 0, px(6f), 0) })
            addView(info, lin(MATCH, WRAP).apply { setMargins(px(side), px(8f), px(side), 0) })
        }
    }

    /** 1 粒の紙・2 ジャケットの余光・5 白い紙に墨 */
    private fun skinPlainView(pic: View): View {
        val center = skin != Skins.PAPER && !land
        val info = LinearLayout(this).apply {
            addView(skinNames(if (land) 22f else 24f, center, skin != Skins.PAPER, plus = !center), lin(MATCH, WRAP))
            addView(skinSeek(if (skin == Skins.GRAIN) SkinSeek.SAND else SkinSeek.LINE, 44f), lin(MATCH, px(44f)).apply { topMargin = px(if (land) 4f else 12f) })
            skinTimes(this)
            addView(skinRow(skinKeys(true)), lin(MATCH, WRAP).apply { topMargin = px(if (land) 6f else 12f) })
        }
        return skinSplit(skinTimer(), skinStage(pic, center), info)
    }

    /** 3 砂の地平：砂の山をなぞると、曲の位置が動く。ボタンは山のすその上 */
    private fun skinDunesView(pic: View): View {
        val info = LinearLayout(this)
        val pad = if (land) 0 else px(24f)
        info.addView(skinNames(if (land) 22f else 24f, false, false, plus = true), lin(MATCH, WRAP).apply { setMargins(pad, 0, pad, 0) })
        val grip = if (land) 84f else 104f
        val keys = skinRow(skinKeys(false))
        info.addView(FrameLayout(this).apply {
            addView(skinSeek(SkinSeek.DUNE, 0f).apply { this.grip = px(grip) }, FrameLayout.LayoutParams(MATCH, px(grip + 84f)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, px(12f), 0)
                skinTimes(this)
                // 砂の上でも読めるように、明るい字に影をつける
                for (x in listOfNotNull(tCur, tDur)) { x.setTextColor(ui.ink); x.setShadowLayer(pxf(4f), 0f, 0f, Color.BLACK) }
                addView(keys, lin(MATCH, WRAP))
            }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        }, lin(MATCH, px(grip + 84f)).apply { topMargin = px(6f) })
        return skinSplit(skinTimer(), skinStage(pic, false), info, if (land) 24f else 0f).also {
            if (!land) { it.setPadding(0, px(6f), 0, 0); fuseInfo?.setPadding(px(24f), 0, 0, 0) }
        }
    }

    /** 4 円に集まる操作 */
    private fun skinArcView(pic: View): View {
        val arc = ArcStage(this, land).apply {
            line = ScoreColors.mix(ui.bg, ui.accent, .4f)
            addView(pic)
            for (k in skinKeys(true)) addView(k)
        }
        skinArc = arc
        val stage: View = if (land) arc else FrameLayout(this).apply {
            addView(arc, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(skinPlus(), FrameLayout.LayoutParams(px(48f), px(48f), Gravity.TOP or Gravity.END))
        }
        val info = LinearLayout(this).apply {
            addView(skinNames(if (land) 22f else 25f, !land, plus = land), lin(MATCH, WRAP))
            addView(skinSeek(SkinSeek.LINE, 44f), lin(MATCH, px(44f)).apply { topMargin = px(6f) })
            skinTimes(this)
        }
        return skinSplit(skinTimer(), stage, info, 32f)
    }

    /** 6 すりガラスの操作盤：絵を大きく敷いて、下（横向きは右）に透ける板を重ねる */
    private fun skinGlassView(pic: ScoreView): View {
        val panel = GlassPanel(this, pic, ui.bg).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22f), px(14f), px(22f), px(12f))
            isClickable = true // 板のすき間を触っても、後ろの絵のタップにしない
            skinTimer()?.let { addView(it, lin(MATCH, WRAP)) }
            addView(skinNames(if (land) 21f else 23f, false, plus = true), lin(MATCH, WRAP))
            addView(skinSeek(SkinSeek.LINE, 44f), lin(MATCH, px(44f)))
            skinTimes(this)
            addView(skinRow(skinKeys(false)), lin(MATCH, WRAP))
        }
        return (if (land) OffStage(this, 1.3f, .27f, .5f, true) else OffStage(this, 1.67f, .5f, .41f, false)).apply {
            addView(pic)
            addView(panel, if (land) FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * .47f).toInt(), WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = px(16f) }
            else FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(px(14f), 0, px(14f), px(8f)) })
        }
    }

    /** 8 はみ出す大きな円：絵は右上へはみ出し、左下に大きな題名。縦では、タブの代わりに右上の小さな絵から移る */
    private fun skinBigView(pic: View): View {
        val keys = skinKeys(false)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "fade"
            gravity = Gravity.BOTTOM
            background = skinFade()
            setPadding(px(24f), px(40f), px(20f), px(if (land) 10f else 16f))
            if (land) skinTimer()?.let { addView(it, lin(MATCH, WRAP)) }
            addView(skinNames(if (land) 28f else 34f, false, false), lin(MATCH, WRAP))
            nowTitle?.apply { typeface = Typeface.DEFAULT_BOLD; maxLines = if (land) 1 else 2 }
            addView(skinSeek(SkinSeek.LINE, 40f), lin(MATCH, px(40f)).apply { topMargin = px(6f) })
            skinTimes(this)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // 横向きは左下に「^」があるので、そのぶん右へ寄せる
                if (land) setPadding(px(52f), 0, 0, 0)
                for (k in listOf(keys[1], keys[2], keys[3])) addView(k)
                addView(View(this@MainActivity), lin(0, 1, 1f))
                addView(keys[0]); addView(keys[4]); addView(skinPlus())
            }, lin(MATCH, WRAP).apply { topMargin = px(4f) })
        }
        return (if (land) OffStage(this, 1.55f, .7f, .46f, true) else OffStage(this, 1.78f, .594f, .34f, false)).apply {
            addView(pic)
            addView(info, if (land) FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * .54f).toInt(), MATCH, Gravity.START)
            else FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            if (!land) addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                setPadding(px(24f), px(4f), px(8f), 0)
                skinTimer()?.let { addView(it, lin(0, WRAP, 1f)) }
                for (t in listOf(Tab.SONGS, Tab.SETTINGS)) addView(iconBtn(t.icon, ui.ink, 48f, 13f, t.label) { showTab(t) }.apply {
                    setImageDrawable(IconDrawable(t.icon, ui.ink, true))
                })
            }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        }
    }

    /** 7 消える操作盤：ふだんは絵と曲名だけ。触ると5秒だけ操作が出る */
    private fun skinHushView(pic: View): View {
        val bar = skinTimer()
        val keys = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(skinSeek(SkinSeek.LINE, 44f), lin(MATCH, px(44f)))
            skinTimes(this)
            addView(skinRow(skinKeys(true)), lin(MATCH, WRAP).apply { topMargin = px(4f) })
        }
        val plus = skinPlus()
        val stage = FrameLayout(this).apply {
            addView(pic, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(plus, FrameLayout.LayoutParams(px(48f), px(48f), Gravity.TOP or Gravity.END))
        }
        val names = skinNames(if (land) 20f else 18f, !land).also { nowTitle?.letterSpacing = .12f }
        val info = LinearLayout(this).apply {
            if (land) { addView(names, lin(MATCH, WRAP)); addView(keys, lin(MATCH, WRAP).apply { topMargin = px(6f) }) }
            else { addView(keys, lin(MATCH, WRAP)); addView(names, lin(MATCH, WRAP).apply { topMargin = px(14f) }) }
        }
        hushParts = listOfNotNull(keys, plus, if (timerOn) bar else null)
        main.postDelayed(hushHide, 3500)
        return skinSplit(bar, stage, info)
    }

    /** 6 楽譜（タイマーなし）：円い楽譜と、いつもの曲名・操作。絵のタップで再生・一時停止 */
    private fun buildScoreNow(): View {
        val pic = ScoreView(this).apply {
            contentDescription = "楽譜の絵。タップで再生・一時停止"
            setOnClickListener { togglePlay() }
        }
        swipeTracks(pic)
        fuseView = pic
        val info = buildNowInfo()
        return LinearLayout(this).apply {
            if (land) {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10f), px(6f), px(20f), px(6f))
                addView(pic, lin(0, MATCH, 1.1f))
                addView(info, lin(0, WRAP, 1f).apply { marginStart = px(16f) })
            } else {
                orientation = LinearLayout.VERTICAL
                setPadding(px(22f), px(12f), px(22f), px(8f))
                clipToPadding = false
                // 絵は、左右の余白まで使って大きく出す
                addView(pic, lin(MATCH, 0, 1f).apply { marginStart = -px(16f); marginEnd = -px(16f) })
                addView(info, lin(MATCH, WRAP).apply { topMargin = px(12f) })
            }
        }
    }

    /** タイマーを表示する設定のときの「再生中」画面（見せ方は設定で選ぶ） */
    private fun buildCombo(): View {
        Pomodoro.load(this)
        if (Pomodoro.running && !TimerService.alive) TimerService.sync(this, TimerService.M_NONE)
        if (skin != Skins.NONE) return buildSkin()
        val style = nowStyle()
        return if (style == "split") buildSplit() else buildFuse(style)
    }

    /** 分割（ウォークマンII風）の本体の色：名前・本体・文字とボタン */
    private val bodies = listOf(
        Triple("ブラック", 0xFF26252A.toInt(), 0xFFF2EFE9.toInt()),
        Triple("グレー", 0xFF9DA0A6.toInt(), 0xFF1E1E22.toInt()),
        Triple("レッド", 0xFFC8352E.toInt(), 0xFFFFF4EE.toInt()),
        Triple("ブルー", 0xFF3A63A8.toInt(), 0xFFF2F6FF.toInt()),
        Triple("クリーム", 0xFFEFE4CC.toInt(), 0xFF3A2E22.toInt()),
        Triple("ホワイト", 0xFFF6F5F2.toInt(), 0xFF1C1C1F.toInt()),
        Triple("真っ黒", 0xFF0B0B0D.toInt(), 0xFFF2EFE9.toInt())
    )

    /**
     * 分割（ウォークマンII風）：色を選べる1枚の板の上に、上から 題名・ジャケット・再生・タイマー・進み具合のバー。
     * 再生ボタンとジャケットのタップで、タイマーと曲がいっしょに始まり、いっしょに止まる。
     * タイマーの数字をタップすると、タイマー画面（リセット・次へ・設定）に移る。
     */
    private fun buildSplit(): View {
        val pick = Prefs.bodyColor(this)
        splitAuto = pick < 0 || Lab.COLOR.get(this) == "jacket"
        val card = LinearLayout(this).apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(px(18f), px(18f), px(18f), px(18f))
            elevation = pxf(12f)
        }
        splitCard = card
        nowTitle = tv(if (land) 20f else 22f, Color.WHITE, black = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        nowArtist = tv(13f, Color.WHITE).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nowTitle, lin(MATCH, WRAP))
            addView(nowArtist, lin(MATCH, WRAP).apply { topMargin = px(2f) })
        }
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = roundOutline(pxf(16f))
            clipToOutline = true
            contentDescription = "ジャケット。タップでタイマーと曲を開始・一時停止"
            setOnClickListener { linkToggle() }
        }
        swipeTracks(art)
        jacketArt = art
        val square = SquareBox(this).apply { addView(art, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER)) }
        // タイマーなしの横向き：正方形に切らず、画像の全体を見せる（余白は板の色）
        if (musicOnly && land) wholeBox = square
        // 再生の段：やわらかい丸い板のボタン
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun pillBtn(desc: String, onClick: () -> Unit) = ImageView(this).apply {
            val pd = px(15f)
            setPadding(pd, pd, pd, pd)
            contentDescription = desc
            setOnClickListener { onClick() }
        }
        val prevB = pillBtn("前の曲") { skipPrev() }
        val playB = pillBtn("タイマーと曲を開始") { linkToggle() }
        val nextB = pillBtn("次の曲") { skipNext() }
        row.addView(prevB, lin(0, px(54f), 1f))
        row.addView(playB, lin(0, px(54f), 1.6f).apply { marginStart = px(10f); marginEnd = px(10f) })
        row.addView(nextB, lin(0, px(54f), 1f))
        linkBtn = playB
        splitPills = listOf(prevB to Icon.PREV, playB to Icon.PLAY, nextB to Icon.NEXT)
        // タイマー（色で作業か休憩かがわかる）と、前と同じ20個の目盛りのバー
        fuseTimerTxt = tv(if (land) 30f else 34f, Color.WHITE, bold = true).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            minHeight = px(48f)
            gravity = Gravity.CENTER_VERTICAL
            background = pressable(null, pxf(10f))
            timeTap(this)
        }
        val splitSeek = seekRow(Color.WHITE, 0x40FFFFFF, Color.WHITE)
        val ticks = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        splitTicks = (0 until 20).map {
            View(this).also { v -> ticks.addView(v, lin(0, px(8f), 1f).apply { if (it > 0) marginStart = px(3f) }) }
        }
        if (musicOnly) {
            fuseTimerTxt?.visibility = View.GONE
            ticks.visibility = View.GONE
        }
        if (land) {
            card.addView(square, lin(0, MATCH, 1f))
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(20f), 0, 0, 0)
                // 題名と歌手は、上の端とシークバーのちょうど真ん中に
                addView(View(this@MainActivity), lin(MATCH, 0, 1f))
                addView(names, lin(MATCH, WRAP))
                addView(View(this@MainActivity), lin(MATCH, 0, 1f))
                addView(splitSeek, lin(MATCH, WRAP).apply { bottomMargin = px(6f) })
                addView(row, lin(MATCH, WRAP))
                addView(fuseTimerTxt, lin(MATCH, WRAP).apply { topMargin = px(10f) })
                addView(ticks, lin(MATCH, WRAP).apply { topMargin = px(4f) })
            }, lin(0, MATCH, 1.15f))
        } else {
            card.addView(names, lin(MATCH, WRAP))
            card.addView(square, lin(MATCH, 0, 1f).apply { topMargin = px(14f); bottomMargin = px(8f) })
            card.addView(splitSeek, lin(MATCH, WRAP).apply { bottomMargin = px(8f) })
            card.addView(row, lin(MATCH, WRAP))
            card.addView(fuseTimerTxt, lin(MATCH, WRAP).apply { topMargin = px(14f) })
            card.addView(ticks, lin(MATCH, WRAP).apply { topMargin = px(6f) })
        }
        // ジャケットに合わせるとき、今の曲の色がまだ出ていなければ作り直してもらう
        if (splitAuto && lastTintKey != artKey) artKey = Int.MIN_VALUE
        applySplitBody(splitColor())
        refreshFuse()
        // 横向きでは左下の「^」を半透明にして板の上に重ねるので、下の余白はとらない（全画面のときはできるだけ下まで）
        if (edgeSplit()) {
            // 全画面の横向き：板を画面の端いっぱいまで広げる（角の丸みはそのまま）。
            // カメラの穴や切り欠きには板の色だけがかかり、ジャケットとボタンは避けて置く
            ViewCompat.setOnApplyWindowInsetsListener(card) { v, ins ->
                val cut = ins.getInsets(WindowInsetsCompat.Type.displayCutout())
                val base = px(18f)
                v.setPadding(
                    maxOf(base, if (cut.left > 0) cut.left + px(6f) else 0), base,
                    maxOf(base, if (cut.right > 0) cut.right + px(6f) else 0), base
                )
                ins
            }
            return FrameLayout(this).apply { addView(card, FrameLayout.LayoutParams(MATCH, MATCH)) }
        }
        return FrameLayout(this).apply {
            setPadding(px(16f), px(if (land) 8f else 12f), px(16f), px(if (land) 10f else 14f))
            addView(card, FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    /** 分割の板を画面の端まで広げるか（横向きで全画面表示のとき） */
    private fun edgeSplit() = land && timerOn && nowStyle() == "split" && Prefs.immersive(this)

    /**
     * 分割の横向きのときだけ、カメラの切り欠きの横（ふだんは黒い帯になるところ）まで画面を使う。
     * ほかの画面では元に戻して、文字やボタンが切り欠きにかからないようにする。
     */
    private fun applyEdge() {
        val on = tab == Tab.NOW && edgeSplit()
        if (on != edgeOn) {
            edgeOn = on
            WindowCompat.setDecorFitsSystemWindows(window, !on)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode =
                    if (on) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                window.attributes = lp
            }
            applyImmersive(this)
        }
        if (on) splitCard?.let { ViewCompat.requestApplyInsets(it) }
    }

    /** 分割の板を塗る（文字とボタンの色は、板の明るさに合わせて白か黒） */
    /** 板の色を決める順番。ふだんは プレイリストの絵の色 → 設定で選んだ色 → ジャケットの色（開発用で変えられる） */
    private fun splitColor(): Int {
        val scene = currentPic()?.tint?.glow
        val picked = bodies.getOrNull(Prefs.bodyColor(this))?.second
        val jacket = if (scene != null) jacketColor else null
        return when (Lab.COLOR.get(this)) {
            "pick" -> picked ?: scene
            "jacket" -> jacket
            else -> scene ?: picked
        } ?: lastTint?.glow ?: 0xFF3A3840.toInt()
    }

    private fun applySplitBody(body: Int) {
        val card = splitCard ?: return
        val pick = bodies.getOrNull(Prefs.bodyColor(this))?.takeIf { it.second == body }
        val ink = pick?.third ?: if (ColorUtils.calculateLuminance(body) > 0.45) 0xFF1E1E22.toInt() else 0xFFF6F3EE.toInt()
        splitInk = ink
        val soft = if (ColorUtils.calculateLuminance(body) > 0.45) 0x1F000000 else 0x29FFFFFF
        card.background = roundRect(body, pxf(26f), px(1f), 0x22FFFFFF)
        nowTitle?.setTextColor(ink)
        nowArtist?.setTextColor(ColorUtils.setAlphaComponent(ink, 0xBF))
        seek?.progressTintList = ColorStateList.valueOf(ink)
        seek?.thumbTintList = ColorStateList.valueOf(ink)
        seek?.progressBackgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x40))
        tCur?.setTextColor(ColorUtils.setAlphaComponent(ink, 0xB3))
        tDur?.setTextColor(ColorUtils.setAlphaComponent(ink, 0xB3))
        for ((b, icon) in splitPills) {
            val filled = b === linkBtn
            b.background = pressable(roundRect(if (filled) ink else soft, pxf(27f)), pxf(27f))
            if (!filled) b.setImageDrawable(IconDrawable(icon, ink))
        }
        linkIcon = body
        linkShown = null
        splitLit = -1
        refreshLink()
        refreshFuse()
    }

    /**
     * 融合デザイン：タイマーと曲をひとつの絵にまとめた再生中画面（リング・CD・カセット）。
     * タイマーと曲は連動していて、再生のボタンと絵のタップは「タイマーと曲の開始・一時停止」。
     */
    private fun buildFuse(style: String): View {
        val tapeLand = land && style == "tape"

        // ── 上：タイマーの情報と、リセット・次へ
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fuseInfo = tv(14f, ui.mute, bold = true).apply {
            minHeight = px(44f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(px(6f), 0, px(6f), 0)
            background = pressable(null, pxf(12f))
            timeTap(this)
        }
        bar.addView(fuseInfo, lin(0, WRAP, 1f))
        val chipBg = if (tapeLand) 0x33FFFFFF else tCard()
        bar.addView(iconBtn(Icon.REPEAT, Color.WHITE, 40f, 11f, "タイマーをリセット") { timerReset() }.apply {
            background = pressableOval(oval(chipBg))
        })
        bar.addView(iconBtn(Icon.NEXT, Color.WHITE, 40f, 12f, "次の時間へ進む") { timerSkip() }.apply {
            background = pressableOval(oval(chipBg))
        }, lin(px(40f), px(40f)).apply { marginStart = px(8f) })

        // ── 真ん中の絵（タップでタイマーと曲を開始・一時停止）
        val pic: FuseView = when (style) {
            "cd" -> CdFuseView(this)
            "tape" -> TapeFuseView(this).apply { alignTop = !land }
            "score" -> ScoreView(this).apply { ringTimer = true }
            else -> RingFuseView(this)
        }
        pic.contentDescription = "タイマーの残り時間と今の曲。タップでタイマーと曲を開始・一時停止"
        pic.setOnClickListener { linkToggle() }
        swipeTracks(pic)
        pic.active = true
        fuseView = pic

        // ── 曲名
        val ink = if (tapeLand) Color.WHITE else ui.ink
        val mute = if (tapeLand) 0xCCFFFFFF.toInt() else ui.mute
        nowTitle = tv(if (land) 18f else 21f, ink, black = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = if (land) Gravity.START else Gravity.CENTER
        }
        nowArtist = tv(13.5f, mute).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = if (land) Gravity.START else Gravity.CENTER
        }
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nowTitle, lin(MATCH, WRAP))
            addView(nowArtist, lin(MATCH, WRAP).apply { topMargin = px(2f) })
        }

        // ── 操作の段（見せ方ごとに形を変える）
        val stats = if (style == "ring") ringStats() else null
        val seekV = if (tapeLand) null else seekRow(ui.ink, ui.track, ui.accent)
        val keys: View = when (style) {
            "tape" -> tapeKeys(if (tapeLand) 44f else 58f)
            "cd" -> cdKeys()
            else -> roundKeys()
        }

        refreshFuse()
        val v = when {
            tapeLand -> object : FrameLayout(this) {
                // 横向きのカセット：ふだんはカセット全体と、ジャケット・残り時間だけ。
                // 触ると画面いっぱいのカセットになり、上の暗い帯にタイマー、下の段に曲名とキーが出る。
                override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && !tapeBare) bumpTape()
                    return false
                }
            }.apply {
                val t = pic as TapeFuseView
                addView(pic, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(bar, FrameLayout.LayoutParams(MATCH, px(t.stripDp), Gravity.TOP).apply {
                    setMargins(px(26f), px(18f), px(26f), 0)
                })
                val info = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(names, lin(0, WRAP, 1f))
                    addView(keys, lin(px(260f), WRAP).apply { marginStart = px(12f) })
                }
                addView(info, FrameLayout.LayoutParams(MATCH, px(t.bottomDp - 6f), Gravity.BOTTOM).apply {
                    setMargins(px(80f), 0, px(22f), px(6f))
                })
                tapeParts = listOf(bar, info)
                pic.setOnClickListener { if (tapeBare) showTapeControls(true) else linkToggle() }
                showTapeControls(false, animate = false)
            }
            land -> LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // 左下の「^」ボタンにかからないよう、絵の下に余白をとる（楽譜は丸く、角が空いているので要らない）
                addView(pic, lin(0, MATCH, 1.1f).apply { setMargins(px(12f), px(10f), px(8f), px(if (style == "score") 10f else 54f)) })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(8f), px(8f), px(18f), px(12f))
                    addView(bar, lin(MATCH, WRAP))
                    addView(View(this@MainActivity), lin(MATCH, 0, 1f))
                    if (stats != null) addView(stats, lin(MATCH, WRAP).apply { bottomMargin = px(10f) })
                    addView(names, lin(MATCH, WRAP))
                    if (seekV != null) addView(seekV, lin(MATCH, WRAP).apply { topMargin = px(6f) })
                    addView(keys, lin(MATCH, WRAP).apply { topMargin = px(8f) })
                    addView(View(this@MainActivity), lin(MATCH, 0, 1f))
                }, lin(0, MATCH, 1f))
            }
            style == "tape" -> LinearLayout(this).apply {
                // 縦のカセット：カセットの上の縁に、押し込むキーを並べる
                orientation = LinearLayout.VERTICAL
                setPadding(px(16f), px(8f), px(16f), px(14f))
                addView(bar, lin(MATCH, WRAP))
                addView(View(this@MainActivity), lin(MATCH, 0, 0.5f))
                addView(keys, lin(MATCH, WRAP).apply { setMargins(px(20f), px(10f), px(20f), 0) })
                addView(pic, lin(MATCH, 0, 3f))
                addView(names, lin(MATCH, WRAP).apply { topMargin = px(10f) })
                if (seekV != null) addView(seekV, lin(MATCH, WRAP).apply { topMargin = px(6f) })
                addView(View(this@MainActivity), lin(MATCH, 0, 0.5f))
            }
            else -> LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(16f), px(8f), px(16f), px(14f))
                addView(bar, lin(MATCH, WRAP))
                addView(pic, lin(MATCH, 0, 1f).apply { setMargins(0, px(12f), 0, px(14f)) })
                if (stats != null) addView(stats, lin(MATCH, WRAP).apply { bottomMargin = px(10f) })
                addView(names, lin(MATCH, WRAP))
                if (seekV != null) addView(seekV, lin(MATCH, WRAP).apply { topMargin = px(4f) })
                addView(keys, lin(MATCH, WRAP).apply { topMargin = px(4f) })
            }
        }
        if (style == "score") v.setBackgroundColor(ScoreColors.PAPER) // 線の色は、この黒い紙の上で見えるように選んでいる
        return v
    }

    /** 指で動かせる再生位置のバーと、今の位置・曲の長さ（タイマー表示オンの再生中画面用） */
    private fun seekRow(ink: Int, track: Int, accent: Int): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(track)
            thumbTintList = ColorStateList.valueOf(accent)
            setPadding(px(10f), 0, px(10f), 0)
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
        col.addView(seek, lin(MATCH, px(34f)))
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(10f), 0, px(10f), 0) }
        tCur = tv(12f, ColorUtils.setAlphaComponent(ink, 0xB3)).also { times.addView(it, lin(0, WRAP, 1f)) }
        tDur = tv(12f, ColorUtils.setAlphaComponent(ink, 0xB3)).also { times.addView(it) }
        // 設定で秒数を消しているときは、バーだけにする
        if (Prefs.seekTimes(this)) col.addView(times)
        return col
    }

    /** リング：外の輪（タイマー）と白い点（曲）が何を表すかの手がかり */
    private fun ringStats(): View {
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun stat(label: String, dot: Int): TextView {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), px(8f), px(12f), px(8f))
                background = roundRect(tCard(), pxf(14f))
            }
            box.addView(tv(12f, dot, bold = true).apply { text = label })
            val v = tv(if (land) 20f else 22f, ui.ink, bold = true).apply {
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                maxLines = 1
            }
            box.addView(v)
            stats.addView(box, lin(0, WRAP, 1f).apply { if (stats.childCount > 0) marginStart = px(10f) })
            return v
        }
        fuseTimerTxt = stat("● タイマー", tAccent())
        fuseSongTxt = stat("○ この曲", ui.mute)
        return stats
    }

    /** リング：前の曲・大きな丸の再生（タイマーと曲を連動）・次の曲 */
    private fun roundKeys(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(iconBtn(Icon.PREV, ui.ink, 48f, 13f, "前の曲") { skipPrev() })
        linkBtn = iconBtn(Icon.PLAY, ui.onAccent, 60f, 17f, "タイマーと曲を開始") { linkToggle() }.apply {
            background = pressableOval(oval(ui.accent))
        }
        linkIcon = ui.onAccent
        row.addView(linkBtn, lin(px(60f), px(60f)).apply { marginStart = px(28f); marginEnd = px(28f) })
        row.addView(iconBtn(Icon.NEXT, ui.ink, 48f, 13f, "次の曲") { skipNext() })
        return row
    }

    /** カセット：初代ウォークマンのような、押し込む銀色のキー（◀◀・PLAY・▶▶・STOP） */
    private fun tapeKeys(heightDp: Float): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        fun key(label: String, desc: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = if (label.length > 2) 13f else 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFF2A2E36.toInt())
            contentDescription = desc
            setOnClickListener { onClick() }
        }
        val keys = listOf(
            key("◀◀", "前の曲") { skipPrev() },
            key("PLAY", "タイマーと曲を開始") { if (!linkRunning()) linkToggle() },
            key("▶▶", "次の曲") { skipNext() },
            key("STOP", "タイマーと曲を止める") { if (linkRunning()) linkToggle() }
        )
        keys.forEachIndexed { i, k ->
            row.addView(k, lin(0, px(heightDp), 1f).apply { if (i > 0) marginStart = px(6f) })
        }
        tapeKeyViews = keys
        tapeKeysShown = null
        return row
    }

    /** CD：ディスクマンのような角丸の四角いボタン（◀◀・再生／一時停止・■・▶▶） */
    private fun cdKeys(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun sq(icon: Icon?, label: String, desc: String, light: Boolean, onClick: () -> Unit): View {
            val bg = pressable(roundRect(if (light) 0xFFF2EFE9.toInt() else 0xFF3A3C44.toInt(), pxf(10f)), pxf(10f))
            return if (icon != null) ImageView(this).apply {
                setImageDrawable(IconDrawable(icon, if (light) 0xFF202126.toInt() else 0xFFF2EFE9.toInt()))
                val pd = px(11f)
                setPadding(pd, pd, pd, pd)
                background = bg
                contentDescription = desc
                setOnClickListener { onClick() }
            } else TextView(this).apply {
                text = label
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(0xFFF2EFE9.toInt())
                background = bg
                contentDescription = desc
                setOnClickListener { onClick() }
            }
        }
        row.addView(sq(Icon.PREV, "", "前の曲", false) { skipPrev() }, lin(0, px(46f), 1f))
        val play = sq(Icon.PLAY, "", "タイマーと曲を開始", true) { linkToggle() } as ImageView
        linkBtn = play
        linkIcon = 0xFF202126.toInt()
        row.addView(play, lin(0, px(46f), 1.5f).apply { marginStart = px(8f) })
        row.addView(sq(null, "■", "タイマーと曲を止める", false) { if (linkRunning()) linkToggle() },
            lin(0, px(46f), 1f).apply { marginStart = px(8f) })
        row.addView(sq(Icon.NEXT, "", "次の曲", false) { skipNext() }, lin(0, px(46f), 1f).apply { marginStart = px(8f) })
        return row
    }

    /** 横向きのカセット：操作を出す／しまう */
    private fun showTapeControls(on: Boolean, animate: Boolean = true) {
        val t = fuseView as? TapeFuseView ?: return
        main.removeCallbacks(tapeHide)
        tapeBare = !on
        t.fill = on
        t.plain = !on
        t.contentDescription = if (on) "カセット。タップでタイマーと曲を開始・一時停止" else "カセット。タップで操作を表示"
        for (v in tapeParts) {
            v.animate().cancel()
            if (on) {
                v.visibility = View.VISIBLE
                if (animate) {
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(180).start()
                } else v.alpha = 1f
            } else {
                if (animate) v.animate().alpha(0f).setDuration(220).withEndAction { v.visibility = View.GONE }.start()
                else { v.alpha = 0f; v.visibility = View.GONE }
            }
        }
        if (on) main.postDelayed(tapeHide, 6000)
    }

    /** 操作が出ている間に触ったら、しまうまでの時間をのばす */
    private fun bumpTape() {
        main.removeCallbacks(tapeHide)
        main.postDelayed(tapeHide, 6000)
    }

    /** タイマーと曲をいっしょに動かすボタン（とカセットのキー）を、タイマーの状態に合わせる */
    private fun refreshLink() {
        val run = linkRunning()
        linkBtn?.let { b ->
            if (linkShown != run) {
                linkShown = run
                b.setImageDrawable(IconDrawable(if (run) Icon.PAUSE else Icon.PLAY, linkIcon, skin != Skins.NONE))
                b.contentDescription = (if (playsMusicOnly) "曲" else "タイマーと曲") + if (run) "を一時停止" else "を開始"
            }
        }
        if (tapeKeyViews.isNotEmpty() && tapeKeysShown != run) {
            tapeKeysShown = run
            tapeKeyViews.forEachIndexed { i, k ->
                // 押し込まれているキー：PLAY（動いているとき）・STOP（止まっているとき）
                val down = (i == 1 && run) || (i == 3 && !run)
                k.background = android.graphics.drawable.LayerDrawable(arrayOf(
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        if (down) intArrayOf(0xFFC9CDD3.toInt(), 0xFF9AA0A8.toInt()) else intArrayOf(0xFFEEF0F3.toInt(), 0xFFB3B8BF.toInt())
                    ).apply { cornerRadii = floatArrayOf(pxf(8f), pxf(8f), pxf(8f), pxf(8f), pxf(3f), pxf(3f), pxf(3f), pxf(3f)) },
                    android.graphics.drawable.GradientDrawable().apply {
                        setColor(0x2E000000)
                        cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, pxf(3f), pxf(3f), pxf(3f), pxf(3f))
                    }
                )).apply { setLayerInset(1, 0, k.layoutParams.height - px(if (down) 2f else 6f), 0, 0) }
                k.translationY = if (down) pxf(8f) else 0f
            }
        }
    }

    /** 融合デザイン・分割の画面を、タイマーと曲の今の状態に合わせて更新する */
    private fun refreshFuse() {
        Pomodoro.load(this)
        refreshLink()
        val f = fuseView
        if (f == null && fuseTimerTxt == null) return
        val left = Pomodoro.remaining(this)
        val total = Pomodoro.total(this)
        val secs = (left + 999) / 1000
        val txt = String.format("%02d:%02d", secs / 60, secs % 60)
        val acc = tAccent().let { if (skin == Skins.PAPER) ScoreColors.mix(it, Color.BLACK, .35f) else it }
        val p = Pomodoro.phase
        val tf = if (total > 0) 1f - left.toFloat() / total else 0f
        val c = controller
        val dur = c?.duration ?: 0L
        val pos = c?.currentPosition ?: 0L
        if (f != null) {
            f.timerFrac = tf
            f.timeText = txt
            f.accent = acc
            f.side = if (p == Pomodoro.Phase.WORK) "A" else "B"
            f.songFrac = if (dur > 0) pos.toFloat() / dur else 0f
            f.track = String.format("%02d", (c?.currentMediaItemIndex ?: 0) + 1)
        }
        fuseTimerTxt?.text = txt
        if (f is RingFuseView || f == null) fuseTimerTxt?.setTextColor(acc)
        if (splitTicks.isNotEmpty()) {
            // 前と同じ20個の目盛り：進んだ分だけ、作業・休憩の色で光る
            val lit = (tf * 20).toInt().coerceIn(0, 20)
            val key = lit * 2 + if (p == Pomodoro.Phase.WORK) 0 else 1
            if (key != splitLit) {
                splitLit = key
                val off = ColorUtils.setAlphaComponent(splitInk, 0x40)
                splitTicks.forEachIndexed { i, v -> v.background = roundRect(if (i < lit) acc else off, pxf(3f)) }
            }
        }
        val sep = Lab.separate(this)
        val tapNote = if (!sep) "タップでタイマー画面へ" else if (Pomodoro.running) "タップでタイマーを一時停止" else "タップでタイマーを開始"
        fuseTimerTxt?.contentDescription = "${p.label} 残り${secs / 60}分${secs % 60}秒。$tapNote"
        fuseTimerTxt?.alpha = if (sep && !Pomodoro.running) 0.55f else 1f // 止まっているのが分かるように薄くする
        fuseTimerBar?.progress = (tf * 1000).toInt()
        fuseSongTxt?.text = if (dur > 0) "${fmtMs(pos)} / ${fmtMs(dur)}" else "--:--"
        fuseInfo?.text = "${p.label} ${Pomodoro.minutes(this, p)}分 · 残り $txt" + if (sep) (if (Pomodoro.running) "  ❚❚" else "  ▶") else ""
        fuseInfo?.setTextColor(acc)
        fuseInfo?.contentDescription = "${p.label} 残り${secs / 60}分${secs % 60}秒。$tapNote"
    }

    /** 曲タブの見出し：「曲」と「プレイリスト」を切り替える */
    private fun songsHeader(right: View?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(px(20f), px(18f), px(20f), px(12f))
        }
        listOf(0 to "曲", 1 to "プレイリスト").forEach { (mode, label) ->
            val on = songsMode == mode
            row.addView(tv(if (on) 26f else 18f, if (on) ui.ink else ui.mute, black = on, bold = !on).apply {
                text = label
                minHeight = px(44f)
                gravity = Gravity.BOTTOM
                setPadding(0, 0, px(18f), px(2f))
                contentDescription = label + if (on) "（表示中）" else "に切り替え"
                if (!on) setOnClickListener {
                    songsMode = mode
                    ls = LS.HOME
                    showTab(Tab.SONGS)
                }
            })
        }
        row.addView(View(this), lin(0, 1, 1f))
        if (right != null) row.addView(right, lin(WRAP, WRAP).apply { bottomMargin = px(4f) })
        return row
    }

    private fun showLists() {
        songsMode = 1
        showTab(Tab.SONGS)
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
            val side = px(if (land) 14f else 18f)
            setPadding(side, px(if (land) 12f else 16f), side, px(12f))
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
        swipeTracks(art)
        val box = SquareBox(this).apply {
            clipChildren = false
            clipToPadding = false
            // 横向き：画像を切らず、元の縦横比のまま、枠に収まる最大の大きさで真ん中に出す（どの比率でも中心は動かない）
            if (land) wholeBox = this
            addView(art, FrameLayout.LayoutParams(WRAP, WRAP,
                if (land) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        val content = if (land) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                setPadding(px(20f), px(8f), px(20f), px(8f))
                addView(box, lin(0, MATCH, 1.15f))
                // パネルをジャケットの右側に少し重ねる
                addView(panel, lin(0, WRAP, 0.85f).apply { marginStart = -px(40f) })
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
        top.addView(iconBtn(Icon.PLUS, ui.ink, 40f, 10f, "いまの曲をプレイリストに追加") { addCurrentToList() },
            lin(px(40f), px(40f)).apply { marginStart = px(4f) })
        // タイマーが動いているときだけ、残り時間と一時停止ボタンを出す（タップでタイマー画面へ）
        val tPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), 0, px(4f), 0)
            minimumHeight = px(36f)
            visibility = View.GONE
            setOnClickListener { showTab(Tab.TIMER) }
        }
        nowTimerIcon = ImageView(this).also { tPill.addView(it, lin(px(16f), px(16f))) }
        nowTimerText = tv(13.5f, ui.ink, bold = true).apply {
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }.also { tPill.addView(it, lin(WRAP, WRAP).apply { marginStart = px(6f) }) }
        nowTimerBtn = iconBtn(Icon.PAUSE, ui.ink, 32f, 9f, "タイマーを一時停止") { timerToggle(); refreshNowTimer() }
            .also { tPill.addView(it, lin(px(32f), px(32f)).apply { marginStart = px(2f) }) }
        // タイマーを隠す設定のときは、小さなタイマー表示も出さない
        if (timerOn) {
            nowTimer = tPill
            top.addView(tPill, lin(WRAP, WRAP).apply { marginStart = px(8f) })
        } else {
            nowTimerIcon = null; nowTimerText = null; nowTimerBtn = null
        }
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
        if (Prefs.seekTimes(this)) controls.addView(times)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // 再生ボタンの枠だけ広くして、狭い画面でも丸がつぶれないようにする
        fun cell(v: View, weight: Float = 1f) {
            val f = FrameLayout(this)
            f.addView(v, FrameLayout.LayoutParams(v.layoutParams.width, v.layoutParams.height, Gravity.CENTER))
            row.addView(f, lin(0, WRAP, weight))
        }
        shufBtn = iconBtn(Icon.SHUFFLE, ui.mute, 48f, 12f, "シャッフル") { toggleShuffle() }
        repBtn = iconBtn(Icon.REPEAT, ui.mute, 48f, 12f, "リピート") { nextRepeat() }
        playBtn = iconBtn(Icon.PLAY, ui.onAccent, if (land) 64f else 72f, if (land) 19f else 22f, "再生") { togglePlay() }.apply {
            background = pressableOval(oval(ui.accent))
            elevation = pxf(4f)
        }
        cell(shufBtn!!)
        cell(iconBtn(Icon.PREV, ui.ink, 48f, 12f, "前の曲") { skipPrev() })
        cell(playBtn!!, 1.7f)
        cell(iconBtn(Icon.NEXT, ui.ink, 48f, 12f, "次の曲") { skipNext() })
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
        val has = c != null && c.mediaItemCount > 0
        val m = c?.mediaMetadata
        fuseView?.playing = c?.isPlaying == true
        fuseView?.title = if (has) (m?.title?.toString() ?: "") else "曲を選んでください"
        val title = nowTitle ?: return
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
            playBtn?.setImageDrawable(IconDrawable(if (playing) Icon.PAUSE else Icon.PLAY, ui.onAccent, skin != Skins.NONE))
            playBtn?.contentDescription = if (playing) "一時停止" else "再生"
        }
        val shuf = c?.shuffleModeEnabled == true
        shufBtn?.setImageDrawable(IconDrawable(Icon.SHUFFLE, if (shuf) ui.accent else ui.mute, skin != Skins.NONE))
        shufBtn?.alpha = if (shuf || !ui.jacket) 1f else 0.7f
        val rep = c?.repeatMode ?: Player.REPEAT_MODE_OFF
        repBtn?.setImageDrawable(
            IconDrawable(if (rep == Player.REPEAT_MODE_ONE) Icon.REPEAT_ONE else Icon.REPEAT, if (rep != Player.REPEAT_MODE_OFF) ui.accent else ui.mute, skin != Skins.NONE)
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

    /** いま流しているプレイリストに付いている絵。なければ null（曲のジャケットを出す） */
    private fun currentPic(): Scenery? {
        if ((controller?.mediaItemCount ?: 0) == 0) return null
        return Scenery.of(Lab.picKey(this) {
            val id = Prefs.queueList(this)
            if (id < 0) null else findList(id)?.pic
        })
    }

    private fun updateArt(c: Player?) {
        val m = c?.mediaMetadata
        val seed = "${m?.title ?: ""}"
        val pic = currentPic()
        shownPic = pic
        if (pic != null) {
            // プレイリストの絵：曲が変わっても同じ絵のまま
            val key = "pic:${pic.key}".hashCode()
            artSeed = seed
            if (Lab.COLOR.get(this) == "jacket") findJacketColor(m?.artworkData, seed, "${m?.artist ?: ""}")
            if (key == artKey) applyArtToViews() else {
                artKey = key
                setArt(pic.bitmap(900), pic.tint)
            }
            return
        }
        val data = m?.artworkData
        // 曲が変わった直後は、まだ画像が届いていない。先に読み込んであればそれを出す（一瞬ちがう絵が出ないように）
        val nearId = if (data == null) currentMediaId()?.toLongOrNull() else null
        val near = nearId?.let { nearArt[it]?.bmp }
        val key = data?.contentHashCode() ?: if (near != null) "near:$nearId".hashCode() else (seed.hashCode() xor 0x5bd1e995)
        if (key == artKey) {
            applyArtToViews()
            return
        }
        artKey = key
        artSeed = seed
        if (data == null) {
            setArt(near, Art.tintOf(near, seed))
            return
        }
        val who = "${m.artist ?: ""}"
        val jacket = baseUi.jacket
        val splitAuto = splitAuto
        Thread {
            val b = Art.decodeScaled(data, 900)?.let { Jacket.clean(this, it, seed, who) }
            if (b != null) Jacket.square(this, b) // 画面を止めないよう、ここで作っておく
            val t = if (jacket || splitAuto) Art.tintOf(b, seed) else null
            runOnUiThread { if (artKey == key && !isDestroyed) setArt(b, t) }
        }.start()
    }

    /** 風景を出したまま、流れている曲のジャケットの色だけを調べる（開発用の「いつもジャケット」） */
    private fun findJacketColor(data: ByteArray?, seed: String, who: String) {
        val key = data?.contentHashCode() ?: seed.hashCode()
        if (key == jacketColorKey) return
        jacketColorKey = key
        Thread {
            val t = Art.tintOf(data?.let { Art.decodeScaled(it, 200) }?.let { Jacket.clean(this, it, seed, who) }, seed)
            runOnUiThread {
                if (jacketColorKey == key && !isDestroyed) {
                    jacketColor = t.glow
                    if (splitCard != null) applySplitBody(splitColor())
                }
            }
        }.start()
    }

    private fun setArt(b: Bitmap?, t: Tint?) {
        art = b
        if (t != null) { lastTint = t; lastTintKey = artKey }
        applyArtToViews()
        if (splitCard != null && (t != null || !splitAuto)) applySplitBody(splitColor())
        if (baseUi.jacket && t != null) {
            glow?.setTint(t, true)
            if (skin == Skins.NONE) setBars(t.bg)
        }
    }

    private fun applyArtToViews() {
        val a = art
        retintSkin()
        overBg?.let { bg ->
            // 小さく縮めてから引き伸ばすと、ぼかしたような背景になる（どのAndroidでも動いて軽い）
            val src = a ?: Art.scene(sceneIndex(artSeed), 128)
            bg.setImageBitmap(Bitmap.createScaledBitmap(src, 24, 24, true))
        }
        turntable?.fallback = if (mix) Art.scene(sceneIndex(artSeed), 600) else null
        turntable?.art = a
        fuseView?.let { f ->
            // ジャケットのない曲は、曲名から選んだ絵を使う（同じ曲のあいだは作り直さない）
            if (a == null) {
                if (f.fallback == null || fuseSeed != artSeed) {
                    f.fallback = Art.scene(sceneIndex(artSeed), 600)
                    fuseSeed = artSeed
                }
            } else f.fallback = null
            f.art = a
        }
        jacketArt?.let { iv ->
            val b = a ?: Art.scene(sceneIndex(artSeed), 600)
            iv.setImageBitmap(if (wholeBox != null) b else Jacket.square(this, b))
            wholeBox?.aspect = b.width.toFloat() / b.height
        }
        if (baseUi.jacket) {
            miniArt.setImageBitmap(a?.let { Jacket.square(this, it) } ?: Art.scene(sceneIndex(artSeed), 128))
        } else {
            if (a != null) {
                miniArt.background = DiscDrawable(baseUi.accent)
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
        row.addView(iconBtn(Icon.NEXT, ui.ink, 44f, 12f, "次の曲") { skipNext() }.apply {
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
        col.addView(songsHeader(chip("${songs.size}曲")))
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

    // 「ホーム」から頼まれること
    override val homeSongs get() = songs
    override val homeLists: List<Playlist> get() = lists
    override val homeById get() = byId
    override val homeMessage get() = libraryMessage
    override val playingId get() = currentMediaId()
    override fun homePlay(items: List<Song>, index: Int, name: String) = playQueue(items, index, name, -1L)
    override fun homeOpenList(p: Playlist) { curListId = p.id; ls = LS.DETAIL; showLists() }
    override fun homeAddTo(s: Song) = addToListDialog(s)
    override fun homeShow() = showTab(Tab.HOME)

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

        val add: ImageView? = if (kind == NORMAL) iconBtn(Icon.PLUS, ui.mute, 44f, 12f, "プレイリストに追加") {} else null

        init {
            no?.let { root.addView(it, lin(px(24f), WRAP)) }
            box?.let { root.addView(it, lin(px(24f), px(24f)).apply { marginEnd = px(12f) }) }
            root.addView(thumb, lin(px(44f), px(44f)).apply { if (no != null) marginStart = px(6f) })
            val texts = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(title)
            texts.addView(sub)
            root.addView(texts, lin(0, WRAP, 1f).apply { marginStart = px(12f); marginEnd = px(8f) })
            len?.let { root.addView(it, lin(WRAP, WRAP).apply { marginEnd = px(6f) }) }
            add?.let { root.addView(it) }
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
            row.add?.apply {
                contentDescription = "${s.title}をプレイリストに追加"
                setOnClickListener { addToListDialog(s) }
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
        // タイマーが音量を変えたままなら、手で選んだときは元の音量に戻す
        if (!Pomodoro.running && c.volume < 1f) c.volume = 1f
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
        col.addView(songsHeader(tv(13f, ui.ink, bold = true).apply {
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
                    showLists()
                }
            }
        }
        add.addView(ImageView(this).apply { setImageDrawable(IconDrawable(Icon.PLUS, ui.accent)) }, lin(px(22f), px(22f)))
        add.addView(tv(16f, ui.ink, bold = true).apply { text = "新しいプレイリスト" }, lin(WRAP, WRAP).apply { marginStart = px(10f) })
        col.addView(add, lin(MATCH, px(64f)).apply { setMargins(px(16f), 0, px(16f), px(14f)) })

        if (lists.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply {
                text = "まだプレイリストがありません。\n上のボタンから作るか、「曲」の一覧で、曲の右の「＋」から追加できます。"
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
                    showLists()
                }
            }
            val pic = Scenery.of(pl.pic)
            card.addView(if (pic != null) sceneryImage(pic, 480, 12f) else MosaicView(this, !ui.jacket).apply { set(songsOf(pl)) }, lin(MATCH, WRAP))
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
            setOnClickListener { ls = LS.HOME; showLists() }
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

        // 絵を決める場所はここだけ。横向きは高さが足りないので、再生ボタンと同じ行に置く
        val pic = Scenery.of(p.pic)
        val byList = Lab.PIC.get(this) == "list"
        val picBtn = pill(if (byList) "絵：${pic?.label ?: "曲のジャケット"}" else "絵：開発用で指定中", false, if (land) 44f else 40f) {
            if (byList) picDialog(p) else toast("いまは設定の「開発用」で、絵を「${Lab.PIC.label(this)}」にしています")
        }
        if (land) r1.addView(picBtn, lin(WRAP, WRAP).apply { marginStart = px(8f) })
        else head.addView(picBtn, lin(WRAP, WRAP).apply { topMargin = px(8f) })

        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(pill("＋ 曲を追加", false, 40f) {
            picks.clear()
            ls = LS.PICK
            showLists()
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
                showLists()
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
                        showLists()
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
        showLists()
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
        head.addView(tv(13f, ui.mute).apply { text = "「${p.name}」に入れる曲を選んでください。左の □ を上下になぞると、まとめて選べます" }, lin(WRAP, WRAP).apply { topMargin = px(4f) })
        col.addView(head)
        if (songs.isEmpty()) {
            col.addView(tv(14f, ui.mute).apply { text = libraryMessage; setPadding(px(22f), px(12f), px(22f), 0) }, lin(MATCH, 0, 1f))
        } else {
            val inList = p.items.map { it.songId }.toHashSet()
            var shown: List<Song> = songs.toList()
            val adapter = object : BaseAdapter() {
                override fun getCount() = shown.size
                override fun getItem(position: Int) = shown[position]
                override fun getItemId(position: Int) = shown[position].id
                override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                    val row = (convertView?.tag as? Row) ?: Row(PICK)
                    val s = shown[position]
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
                    // 長押ししてそのまま動かしても、なぞって選べる
                    row.root.setOnLongClickListener { (parent as? DragSelectList)?.begin(position); true }
                    return row.root
                }
            }
            listAdapter = adapter
            // 検索して、出ている曲だけをまとめて選べる。検索し直しても、選んだ曲はそのまま
            val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            tools.addView(EditText(this).apply {
                hint = "曲名・アーティストで検索"
                setHintTextColor(if (ui.jacket) 0xB3FFFFFF.toInt() else 0xFF8A848F.toInt())
                setTextColor(ui.ink)
                textSize = 15f
                isSingleLine = true
                background = roundRect(if (ui.jacket) 0x47000000 else ui.surface, pxf(14f))
                setPadding(px(14f), 0, px(14f), 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val q = s?.toString()?.trim().orEmpty()
                        shown = songs.filter { q.isEmpty() || it.title.contains(q, true) || it.artist.contains(q, true) }
                        adapter.notifyDataSetChanged()
                    }
                })
            }, lin(0, px(46f), 1f))
            tools.addView(pill("すべて選ぶ", false, 44f) {
                // 出ている曲（もう入っている曲は除く）をまとめて選ぶ。全部選んであるときは外す
                val ids = shown.map { it.id }.filter { it !in inList }
                if (ids.isNotEmpty() && ids.all { it in picks }) picks.removeAll(ids.toSet()) else picks.addAll(ids)
                adapter.notifyDataSetChanged()
                updatePickButton()
            }, lin(WRAP, WRAP).apply { marginStart = px(8f) })
            col.addView(tools, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(8f)) })
            col.addView(DragSelectList(this, px(62f)).apply {
                divider = null
                setSelector(android.R.color.transparent)
                setPadding(px(8f), 0, px(8f), 0)
                this.adapter = adapter
                // なぞる：始めの行が未選択なら「選ぶ」、選択済みなら「外す」。指を戻すと、通り過ぎた分は元に戻る
                val before = LinkedHashSet<Long>()
                var turnOn = true
                onBegin = { i ->
                    before.clear()
                    before.addAll(picks)
                    turnOn = shown.getOrNull(i)?.id !in picks
                }
                onRange = { from, to ->
                    picks.clear()
                    picks.addAll(before)
                    for (i in minOf(from, to)..maxOf(from, to)) {
                        val id = shown.getOrNull(i)?.id ?: continue
                        if (!turnOn) picks.remove(id) else if (id !in inList) picks.add(id)
                    }
                    // 見えている行だけ描き直す
                    for (k in 0 until childCount) {
                        val i = firstVisiblePosition + k
                        if (i < adapter.count) adapter.getView(i, getChildAt(k), this)
                    }
                    updatePickButton()
                }
            }, lin(MATCH, 0, 1f))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(if (land) 76f else 16f), px(10f), px(16f), px(6f))
        }
        bar.addView(pill("キャンセル", false, 52f) {
            picks.clear()
            ls = LS.DETAIL
            showLists()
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
            showLists()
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
                showLists()
            }
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
    }

    private fun sceneryImage(s: Scenery, size: Int, radius: Float): View = SquareImage(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setImageBitmap(s.bitmap(size))
        outlineProvider = roundOutline(pxf(radius))
        clipToOutline = true
    }

    /**
     * プレイリストの絵を選ぶ。曲に合わせて変わるもの（ジャケット）と、ずっと同じもの（風景）を並べる。
     */
    private fun picDialog(p: Playlist) = picChooser("「${p.name}」の絵", p.pic, songsOf(p)) { key ->
        p.pic = key
        savePlaylists()
        picChanged()
        showLists()
    }

    /** 絵を選び直したあとに、再生中の絵とロック画面の壁紙に反映する */
    private fun picChanged() {
        updateArt(controller)
        controller?.mediaMetadata?.let { WallpaperHelper.apply(this, it, force = true) }
    }

    private fun picChooser(title: String, now: String, sample: List<Song>, onPick: (String) -> Unit) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18f), px(10f), px(18f), px(6f))
        }
        var dlg: AlertDialog? = null
        fun choose(key: String) {
            dlg?.dismiss()
            onPick(key)
        }
        fun head(t: String, top: Float) = col.addView(tv(12.5f, 0xFFB5B0BB.toInt(), bold = true).apply {
            text = t
            setPadding(px(4f), px(top), 0, px(6f))
        })
        fun card(key: String, label: String, picture: View): View {
            val on = now == key
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(7f), px(7f), px(7f), px(9f))
                background = pressable(roundRect(if (on) 0x26FFFFFF else 0, pxf(16f), px(if (on) 2f else 1f), if (on) ui.accent else 0x33FFFFFF), pxf(16f))
                contentDescription = label + if (on) "（選択中）" else ""
                setOnClickListener { choose(key) }
                addView(picture, lin(MATCH, WRAP))
                addView(tv(13f, 0xFFF2EFE9.toInt(), bold = on).apply {
                    text = label
                    gravity = Gravity.CENTER
                    maxLines = 1
                }, lin(MATCH, WRAP).apply { topMargin = px(7f) })
            }
        }
        val per = if (land) 4 else 2
        fun grid(cards: List<View>) = cards.chunked(per).forEach { line ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until per) {
                val v = line.getOrNull(i) ?: View(this)
                r.addView(v, lin(0, WRAP, 1f).apply { if (i > 0) marginStart = px(8f) })
            }
            col.addView(r, lin(MATCH, WRAP).apply { bottomMargin = px(8f) })
        }
        head("曲に合わせて変わる", 0f)
        grid(listOf(card("", "曲のジャケット", MosaicView(this, !ui.jacket).apply { set(sample) })))
        head("ずっと同じ", 6f)
        grid(Scenery.ALL.map { card(it.key, it.label, sceneryImage(it, 320, 11f)) })
        dlg = dialog()
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(col) })
            .setNegativeButton("閉じる", null)
            .show()
    }

    /** 曲タブで長押ししたとき：どのプレイリストに入れるか選ぶ */
    /** ジャケットの出し方を変えたあとに、覚えていた絵を捨てて読み直す */
    private fun reloadJackets() {
        Art.forget()
        nearArt.clear()
        artKey = Int.MIN_VALUE
        jacketColorKey = null
        listAdapter?.notifyDataSetChanged()
        refresh()
        controller?.mediaMetadata?.let { WallpaperHelper.apply(this, it, force = true) }
    }

    /** 自動の見分けが外れた曲のために、出し方を曲ごとに選ぶ */
    private fun jacketDialog(s: Song) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("「${s.title}」のジャケット")
            .setSingleChoiceItems(Jacket.MODES.toTypedArray(), Jacket.mode(this, s.title, s.artist)) { d, which ->
                Jacket.setMode(this, s.title, s.artist, which)
                d.dismiss()
                reloadJackets()
                if (tab == Tab.HOME || tab == Tab.SONGS && songsMode == 1) showTab(tab)
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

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
            .setNeutralButton("ジャケット") { _, _ -> jacketDialog(s) }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    // ───────────────────────── タイマータブ（ポモドーロ）

    private val amberWork = 0xFFF4B740.toInt()
    private val amberBreak = 0xFF6FD3B0.toInt()
    /** タイマーの色の候補（設定で作業中・休憩中それぞれ選べる） */
    private val phaseColors = listOf(
        "黄" to 0xFFF4B740.toInt(), "緑" to 0xFF6FD3B0.toInt(), "赤" to 0xFFFF6B5A.toInt(), "青" to 0xFF6FB7FF.toInt(),
        "紫" to 0xFFB98EE8.toInt(), "桃" to 0xFFF28BB8.toInt(), "白" to 0xFFFFFFFF.toInt(), "黒" to 0xFF141416.toInt()
    )
    private fun phaseColor(work: Boolean): Int {
        val i = if (work) Prefs.workColor(this) else Prefs.breakColor(this)
        return phaseColors.getOrNull(i)?.second ?: if (work) amberWork else amberBreak
    }
    private fun tAccent() = phaseColor(Pomodoro.phase == Pomodoro.Phase.WORK)
    private fun tCard() = if (ui.jacket) 0xD91A1C22.toInt() else 0xFF1E1E22.toInt()

    private fun buildTimer(): View {
        Pomodoro.load(this)
        if (Pomodoro.running && !TimerService.alive) TimerService.sync(this, TimerService.M_NONE)
        return if (tsSettings) buildTimerSettings() else buildTimerMain()
    }

    private fun digitCard(sizeSp: Float, heightDp: Float): Pair<FrameLayout, TextView> {
        val t = TextView(this).apply {
            textSize = sizeSp
            setTextColor(0xFFF4F1EA.toInt())
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.02f
        }
        val f = FrameLayout(this).apply {
            background = roundRect(tCard(), pxf(18f))
            minimumHeight = px(heightDp)
            addView(t, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        }
        return f to t
    }

    private fun buildTimerMain(): View {
        // 時間の表示（めくらない大きな数字のカード）と、経過の目盛り
        val digits = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val (cm, tm) = digitCard(if (land) 92f else 108f, if (land) 150f else 170f)
        val (cs, ts) = digitCard(if (land) 92f else 108f, if (land) 150f else 170f)
        tmMM = tm; tmSS = ts; tmCards = listOf(cm, cs)
        digits.addView(cm, lin(0, px(if (land) 150f else 170f), 1f))
        val colon = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val d1 = View(this@MainActivity); val d2 = View(this@MainActivity)
            addView(d1, lin(px(10f), px(10f)).apply { bottomMargin = px(22f) })
            addView(d2, lin(px(10f), px(10f)))
            tmColon = listOf(d1, d2)
        }
        digits.addView(colon, lin(px(28f), MATCH))
        digits.addView(cs, lin(0, px(if (land) 150f else 170f), 1f))
        digits.contentDescription = "残り時間"
        tmDigits = digits

        val ticks = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        tmTicks = (0 until 20).map {
            View(this).also { v -> ticks.addView(v, lin(0, px(20f), 1f).apply { if (it > 0) marginStart = px(4f) }) }
        }
        val infoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tmInfo = tv(12.5f, ui.mute).also { infoRow.addView(it, lin(0, WRAP, 1f)) }
        tmCycle = tv(12.5f, ui.mute).also { infoRow.addView(it) }

        val clock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(digits, lin(MATCH, WRAP))
            addView(ticks, lin(MATCH, WRAP).apply { topMargin = px(22f) })
            addView(infoRow, lin(MATCH, WRAP).apply { topMargin = px(8f) })
        }

        // 作業／休憩の切り替え
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tmModes = Pomodoro.Phase.values().map { p ->
            TextView(this).apply {
                text = p.label
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                minHeight = px(44f)
                setOnClickListener {
                    val was = Pomodoro.running
                    Pomodoro.setPhase(this@MainActivity, p)
                    TimerService.sync(this@MainActivity, if (was) TimerService.M_PAUSE else TimerService.M_NONE)
                    refreshTimer()
                }
            }.also { v -> modes.addView(v, lin(0, WRAP, 1f).apply { if (p.ordinal > 0) marginStart = px(8f) }) }
        }

        // 操作ボタン
        val ctrl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun side(label: String, on: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(ui.ink)
            typeface = Typeface.DEFAULT_BOLD
            background = pressable(roundRect(tCard(), pxf(16f), px(1f), 0xFF3A3A40.toInt()), pxf(16f))
            setOnClickListener { on() }
        }
        ctrl.addView(side("リセット") { timerReset() }, lin(0, px(64f), 1f))
        tmBtn = TextView(this).apply {
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(0xFF121214.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { timerToggle() }
        }
        ctrl.addView(tmBtn, lin(0, px(64f), 1.7f).apply { marginStart = px(10f); marginEnd = px(10f) })
        ctrl.addView(side("スキップ") { timerSkip() }, lin(0, px(64f), 1f))

        // いま流れている曲と、この時間の曲の設定
        val music = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = pressable(roundRect(tCard(), pxf(16f)), pxf(16f))
            contentDescription = "曲と時間の設定を開く"
            setOnClickListener { tsSettings = true; showTab(Tab.TIMER) }
        }
        val songRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tmNote = ImageView(this).also { songRow.addView(it, lin(px(20f), px(20f))) }
        tmSong = tv(14.5f, ui.ink, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        songRow.addView(tmSong, lin(0, WRAP, 1f).apply { marginStart = px(10f) })
        music.addView(songRow)
        tmMusic = tv(12.5f, ui.mute).apply { maxLines = 2 }
        music.addView(tmMusic, lin(MATCH, WRAP).apply { topMargin = px(6f) })

        // 記録（今日と直近7日）
        val hist = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = roundRect(tCard(), pxf(16f))
        }
        val (n, m) = Pomodoro.today(this)
        hist.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(tv(13f, ui.mute, bold = true).apply { text = "記録" }, lin(0, WRAP, 1f))
            addView(tv(13f, ui.ink).apply { text = "今日 ${n}回 · ${m / 60}時間${m % 60}分" })
        })
        val week = Pomodoro.week(this)
        val top = maxOf(1, week.maxOf { it.second })
        val bars = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        week.forEachIndexed { i, (label, cnt) ->
            val colv = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                contentDescription = "${label}曜 ${cnt}回"
            }
            colv.addView(tv(10.5f, ui.mute).apply { text = if (cnt > 0) "$cnt" else ""; gravity = Gravity.CENTER })
            colv.addView(View(this).apply {
                background = roundRect(if (i == 6) amberWork else 0xFF4A4A52.toInt(), pxf(4f))
            }, lin(px(18f), px(4f + 40f * cnt / top)))
            colv.addView(tv(11f, if (i == 6) ui.ink else ui.mute).apply { text = label; gravity = Gravity.CENTER })
            bars.addView(colv, lin(0, px(78f), 1f))
        }
        hist.addView(bars, lin(MATCH, WRAP).apply { topMargin = px(8f) })

        val setBtn = pill("曲と時間の設定", false, 44f) { tsSettings = true; showTab(Tab.TIMER) }

        tmToday = chip("")
        val head = header("タイマー", tmToday)

        val view: View = if (land) {
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, px(16f), px(60f))
                addView(head)
                addView(modes, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, 0, px(12f)) })
                addView(ctrl, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, 0, px(12f)) })
                addView(music, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, 0, px(12f)) })
                addView(hist, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, 0, px(12f)) })
                addView(setBtn, lin(WRAP, WRAP).apply { marginStart = px(16f) })
            }
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(FrameLayout(this@MainActivity).apply {
                    setPadding(px(24f), px(12f), px(8f), px(52f))
                    addView(clock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
                }, lin(0, MATCH, 1f))
                addView(ScrollView(this@MainActivity).apply { addView(right) }, lin(0, MATCH, 1f))
            }
        } else {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, px(20f))
                addView(head)
                addView(modes, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(18f)) })
                addView(clock, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(20f)) })
                addView(ctrl, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(14f)) })
                addView(music, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(12f)) })
                addView(hist, lin(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(12f)) })
                addView(setBtn, lin(WRAP, WRAP).apply { marginStart = px(16f) })
            }
            ScrollView(this).apply { addView(col) }
        }
        refreshTimer()
        return view
    }

    private fun srcLabel(src: String): String = when {
        src == "all" -> "すべての曲"
        src == "none" -> "曲を流さない"
        src.startsWith("list:") -> findList(src.removePrefix("list:").toLongOrNull() ?: -1L)?.let { "プレイリスト「${it.name}」" } ?: "（消えたプレイリスト）"
        else -> src
    }

    private fun refreshTimer() {
        refreshFuse()
        val mm = tmMM ?: return
        Pomodoro.load(this)
        val left = Pomodoro.remaining(this)
        val total = Pomodoro.total(this)
        val secs = (left + 999) / 1000
        mm.text = String.format("%02d", secs / 60)
        tmSS?.text = String.format("%02d", secs % 60)
        tmDigits?.contentDescription = "残り ${secs / 60}分${secs % 60}秒"
        val acc = tAccent()
        val frac = if (total > 0) 1f - left.toFloat() / total else 0f
        val lit = (frac * 20).toInt().coerceIn(0, 20)
        tmTicks.forEachIndexed { i, v -> v.background = roundRect(if (i < lit) acc else 0xFF3A3A40.toInt(), pxf(3f)) }
        tmColon.forEach { it.background = oval(acc) }
        val p = Pomodoro.phase
        tmInfo?.text = "${p.label} ${Pomodoro.minutes(this, p)}分 · ${(frac * 100).toInt()}% 経過"
        val cyc = Pomodoro.cycles(this)
        tmCycle?.text = if (p == Pomodoro.Phase.WORK) "${cyc}回中 ${Pomodoro.cycle + 1}回目" else "長い休憩まで あと${maxOf(0, cyc - Pomodoro.cycle)}回"
        tmModes.forEachIndexed { i, v ->
            val on = Pomodoro.Phase.values()[i] == p
            v.setTextColor(if (on) acc else ui.mute)
            v.background = pressable(roundRect(if (on) tCard() else 0, pxf(12f), px(1f), if (on) acc else 0xFF3A3A40.toInt()), pxf(12f))
        }
        tmBtn?.apply {
            text = if (Pomodoro.running) "一時停止" else if (Pomodoro.fresh(this@MainActivity)) "開始" else "再開"
            background = pressable(roundRect(acc, pxf(16f)), pxf(16f))
        }
        val (n, m) = Pomodoro.today(this)
        tmToday?.text = "今日 ${n}回"
        tmToday?.contentDescription = "今日 ${n}回 ${m}分"
        tmNote?.setImageDrawable(IconDrawable(Icon.NOTE, acc))
        val c = controller
        val title = c?.mediaMetadata?.title
        tmSong?.text = if (c != null && title != null && c.mediaItemCount > 0) {
            val a = c.mediaMetadata.artist
            if (a.isNullOrEmpty()) title else "$title — $a"
        } else "曲は流れていません"
        val mu = Pomodoro.music(this, p)
        tmMusic?.text = "${if (p == Pomodoro.Phase.WORK) "作業中" else "休憩中"}の曲：${srcLabel(mu.src)}" +
            if (mu.src == "none") "" else " · ${if (mu.shuffle) "ランダム" else "順番"} · 音量${mu.volume}%"
    }

    /** 再生中画面の小さなタイマー表示を更新する */
    private fun refreshNowTimer() {
        val pill = nowTimer ?: return
        Pomodoro.load(this)
        // タイマーを表示しない設定のときは、小さな表示も出さない
        val active = timerOn && (Pomodoro.running || !Pomodoro.fresh(this))
        pill.visibility = if (active) View.VISIBLE else View.GONE
        nowChip?.visibility = if (active) View.GONE else if ((controller?.mediaItemCount ?: 0) > 0) View.VISIBLE else View.GONE
        if (!active) return
        val acc = tAccent()
        val secs = (Pomodoro.remaining(this) + 999) / 1000
        val label = "${Pomodoro.phase.label} ${String.format("%02d:%02d", secs / 60, secs % 60)}"
        nowTimerText?.text = label
        nowTimerText?.setTextColor(acc)
        nowTimerIcon?.setImageDrawable(IconDrawable(Icon.TIMER, acc))
        pill.background = pressable(roundRect(0x47000000, pxf(18f), px(1f), acc), pxf(18f))
        pill.contentDescription = "タイマー ${Pomodoro.phase.label} 残り${secs / 60}分${secs % 60}秒。タップでタイマー画面へ"
        nowTimerBtn?.setImageDrawable(IconDrawable(if (Pomodoro.running) Icon.PAUSE else Icon.PLAY, ui.ink))
        nowTimerBtn?.contentDescription = if (Pomodoro.running) "タイマーを一時停止" else "タイマーを再開"
    }

    /** 残り時間のタップ：ふだんはタイマー画面へ。「別々に動く」のときはタイマーだけを動かし、長押しでタイマー画面へ */
    private fun timeTap(v: View) {
        if (Lab.separate(this)) {
            v.setOnClickListener { timerToggle() }
            if (!lockMode) v.setOnLongClickListener { showTab(Tab.TIMER); true }
        } else if (!lockMode) v.setOnClickListener { showTab(Tab.TIMER) }
    }

    /** 分割の再生ボタンとジャケット：タイマーと曲をいっしょに動かす（タイマーを使わない設定のロック画面では曲だけ） */
    private fun linkToggle() = if (playsMusicOnly) togglePlay() else timerToggle()

    private fun timerToggle() {
        Pomodoro.load(this)
        if (Pomodoro.running) {
            Pomodoro.pause(this)
            TimerService.sync(this, TimerService.M_PAUSE)
        } else {
            val fresh = Pomodoro.fresh(this)
            Pomodoro.start(this)
            TimerService.sync(this, if (fresh) TimerService.M_START else TimerService.M_RESUME)
        }
        refreshTimer()
    }

    private fun timerReset() {
        Pomodoro.reset(this)
        if (TimerService.alive) TimerService.sync(this, TimerService.M_RESTORE)
        else controller?.let { if (it.volume < 1f) it.volume = 1f }
        refreshTimer()
    }

    private fun timerSkip() {
        val was = Pomodoro.running
        Pomodoro.advance(this, completed = false, keepRunning = was)
        TimerService.sync(this, if (was) TimerService.M_PHASE else TimerService.M_NONE)
        refreshTimer()
    }

    private fun mkSwitch(label: String, on: Boolean, change: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 15f
        setTextColor(ui.ink)
        isChecked = on
        thumbTintList = ColorStateList.valueOf(if (on) amberWork else 0xFFDDDDDD.toInt())
        trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
        setPadding(px(4f), px(8f), px(4f), px(8f))
        setOnCheckedChangeListener { b, v ->
            (b as Switch).thumbTintList = ColorStateList.valueOf(if (v) amberWork else 0xFFDDDDDD.toInt())
            change(v)
        }
    }

    private fun buildTimerSettings(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(12f), px(20f), px(if (land) 60f else 28f)) }
        scroll.addView(col)
        col.addView(tv(14f, ui.mute).apply {
            text = "← タイマー"
            minHeight = px(44f)
            gravity = Gravity.CENTER_VERTICAL
            background = pressable(null, pxf(12f))
            setOnClickListener { tsSettings = false; showTab(Tab.TIMER) }
        })
        col.addView(tv(26f, ui.ink, black = true).apply { text = "曲と時間の設定" })
        fun section(t: String) = col.addView(tv(13f, ui.mute, bold = true).apply {
            text = t
            setPadding(0, px(22f), 0, px(6f))
        })

        fun stepper(label: String, get: () -> Int, set: (Int) -> Unit, min: Int, max: Int, step: Int, unit: String) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = px(52f) }
            row.addView(tv(15f, ui.ink).apply { text = label }, lin(0, WRAP, 1f))
            val value = tv(17f, ui.ink, bold = true).apply { gravity = Gravity.CENTER; text = "${get()}$unit" }
            fun btn(sign: String, d: Int) = TextView(this).apply {
                text = sign
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(ui.ink)
                background = pressable(roundRect(tCard(), pxf(22f), px(1f), 0xFF3A3A40.toInt()), pxf(22f))
                contentDescription = "$label を${if (d > 0) "増やす" else "減らす"}"
                setOnClickListener {
                    val v = (get() + d).coerceIn(min, max)
                    set(v)
                    value.text = "$v$unit"
                }
            }
            row.addView(btn("−", -step), lin(px(44f), px(44f)))
            row.addView(value, lin(px(72f), WRAP))
            row.addView(btn("＋", step), lin(px(44f), px(44f)))
            col.addView(row)
        }

        section("時間")
        stepper("作業", { Pomodoro.minutes(this, Pomodoro.Phase.WORK) }, { Pomodoro.setMinutes(this, Pomodoro.Phase.WORK, it) }, 5, 90, 5, "分")
        stepper("休憩", { Pomodoro.minutes(this, Pomodoro.Phase.SHORT) }, { Pomodoro.setMinutes(this, Pomodoro.Phase.SHORT, it) }, 1, 30, 1, "分")
        stepper("長い休憩", { Pomodoro.minutes(this, Pomodoro.Phase.LONG) }, { Pomodoro.setMinutes(this, Pomodoro.Phase.LONG, it) }, 5, 60, 5, "分")
        stepper("長い休憩までの回数", { Pomodoro.cycles(this) }, { Pomodoro.setCycles(this, it) }, 2, 8, 1, "回")
        col.addView(tv(12.5f, ui.mute).apply {
            text = "動いている途中で変えた時間は、次の回から使われます。"
            setPadding(0, px(4f), 0, 0)
        })

        fun musicBlock(p: Pomodoro.Phase) {
            var m = Pomodoro.music(this, p)
            val srcRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(52f)
                background = pressable(null, pxf(12f))
            }
            srcRow.addView(tv(15f, ui.ink).apply { text = "流す曲" }, lin(0, WRAP, 1f))
            val srcVal = tv(14f, amberWork, bold = true).apply { text = srcLabel(m.src) + "  ›"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            srcRow.addView(srcVal, lin(0, WRAP, 1.4f).apply { marginStart = px(8f) })
            srcRow.contentDescription = "流す曲：${srcLabel(m.src)}"
            srcRow.setOnClickListener {
                val keys = listOf("all") + lists.map { "list:${it.id}" } + "none"
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("${if (p == Pomodoro.Phase.WORK) "作業中" else "休憩中"}に流す曲")
                    .setItems(keys.map { srcLabel(it) }.toTypedArray()) { _, which ->
                        m = Pomodoro.Music(keys[which], m.shuffle, m.volume)
                        Pomodoro.setMusic(this, p, m)
                        srcVal.text = srcLabel(m.src) + "  ›"
                        srcRow.contentDescription = "流す曲：${srcLabel(m.src)}"
                    }
                    .setNegativeButton("キャンセル", null)
                    .show()
            }
            col.addView(srcRow)
            col.addView(mkSwitch("ランダムに流す", m.shuffle) { v ->
                m = Pomodoro.Music(m.src, v, m.volume)
                Pomodoro.setMusic(this, p, m)
            })
            val volLabel = tv(15f, ui.ink).apply { text = "音量 ${m.volume}%"; setPadding(0, px(8f), 0, 0) }
            col.addView(volLabel)
            col.addView(SeekBar(this).apply {
                max = 100
                progress = m.volume
                progressTintList = ColorStateList.valueOf(amberWork)
                thumbTintList = ColorStateList.valueOf(amberWork)
                progressBackgroundTintList = ColorStateList.valueOf(0xFF4A4A52.toInt())
                contentDescription = "音量"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { volLabel.text = "音量 $v%" }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {
                        m = Pomodoro.Music(m.src, m.shuffle, s.progress)
                        Pomodoro.setMusic(this@MainActivity, p, m)
                        // 今がその時間で動いているなら、すぐ音量を変える
                        val now = Pomodoro.phase
                        val same = (now == Pomodoro.Phase.WORK) == (p == Pomodoro.Phase.WORK)
                        if (Pomodoro.running && same) controller?.volume = s.progress / 100f
                    }
                })
            }, lin(MATCH, px(40f)))
        }

        section("作業中の曲")
        musicBlock(Pomodoro.Phase.WORK)
        section("休憩中の曲（長い休憩も同じ）")
        musicBlock(Pomodoro.Phase.SHORT)

        section("そのほか")
        col.addView(mkSwitch("終わったら自動で次へ進む", Pomodoro.auto(this)) { Pomodoro.setAuto(this, it) })
        col.addView(mkSwitch("時間になったら知らせる（音・バイブ）", Pomodoro.alert(this)) { Pomodoro.setAlert(this, it) })
        col.addView(tv(12.5f, ui.mute).apply {
            text = "曲は、作業と休憩が切り替わるときに、数秒かけて音量を変えながら切り替わります。タイマーを止めると曲も止まります。"
            setLineSpacing(0f, 1.4f)
            setPadding(0, px(10f), 0, 0)
        })
        return scroll
    }

    // ───────────────────────── 設定タブ

    /**
     * 開発用：まだ決めきっていない決まりごと（Lab）を切り替えて、触って比べるための画面。
     * 迷っている点だけを、決まった選択肢から選ぶ。
     */
    private fun buildLab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18f), px(12f), px(18f), px(if (land) 60f else 24f)) }
        scroll.addView(col)
        fun redraw() {
            labScroll = scroll.scrollY
            showTab(Tab.SETTINGS)
        }
        col.addView(tv(14f, ui.mute).apply {
            text = "← 設定"
            minHeight = px(44f)
            gravity = Gravity.CENTER_VERTICAL
            background = pressable(null, pxf(12f))
            setOnClickListener { labOpen = false; showTab(Tab.SETTINGS) }
        })
        col.addView(tv(28f, ui.ink, black = true).apply { text = "開発用" })
        col.addView(tv(13.5f, ui.mute).apply {
            text = "まだ迷っている決まりを、実際に触って比べるところです。項目をタップすると選べます。"
            setLineSpacing(0f, 1.4f)
        }, lin(MATCH, WRAP).apply { topMargin = px(4f) })

        /** 1行の項目。いま選んでいるものを右に出す */
        fun row(title: String, value: String, changed: Boolean, mark: String, on: () -> Unit) = col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(64f)
            setPadding(px(16f), px(10f), px(14f), px(10f))
            background = pressable(roundRect(if (ui.jacket) 0x47000000 else ui.surface, pxf(16f)), pxf(16f))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv(16f, ui.ink, bold = true).apply { text = title })
                addView(tv(13f, if (changed) ui.accent else ui.mute).apply { text = "いま：$value" }, lin(MATCH, WRAP).apply { topMargin = px(2f) })
            }, lin(0, WRAP, 1f))
            addView(tv(13f, ui.mute).apply { text = mark })
            setOnClickListener { on() }
        }, lin(MATCH, WRAP).apply { topMargin = px(10f) })

        row(Lab.SKIN.title, Lab.SKIN.label(this), Lab.SKIN.changed(this), "見比べる ›") { trySkins() }

        for (ch in Lab.ALL) {
            val now = ch.get(this)
            val open = labFold == ch.key
            row(ch.title, ch.label(this), ch.changed(this), if (open) "閉じる" else "選ぶ ›") { labFold = if (open) "" else ch.key; redraw() }
            if (!open) continue
            col.addView(tv(13.5f, ui.mute).apply { text = ch.question }, lin(MATCH, WRAP).apply { topMargin = px(8f); bottomMargin = px(2f) })
            for ((i, o) in ch.options.withIndex()) {
                val on = o.value == now
                col.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(16f), px(12f), px(16f), px(13f))
                    val stroke = if (on) ui.accent else if (ui.jacket) 0x40FFFFFF else 0xFF3A3640.toInt()
                    background = pressable(roundRect(if (ui.jacket) 0x33000000 else ui.surface, pxf(16f), px(if (on) 2f else 1f), stroke), pxf(16f))
                    contentDescription = o.label + if (on) "（使用中）" else ""
                    setOnClickListener {
                        if (!on) {
                            ch.set(this@MainActivity, o.value)
                            // タイマーが曲の音量を下げたままなら戻す（別々のときは、もうタイマーは音量に触らない）
                            if (ch === Lab.LINK && o.value == "separate") {
                                controller?.let { if (it.volume < 1f) it.volume = 1f }
                            }
                            picChanged()
                            redraw()
                        }
                    }
                    addView(tv(15.5f, if (on) ui.accent else ui.ink, bold = true).apply { text = o.label + if (i == 0) "（標準）" else "" })
                    addView(tv(13f, ui.mute).apply { text = o.note; setLineSpacing(0f, 1.35f) }, lin(MATCH, WRAP).apply { topMargin = px(3f) })
                }, lin(MATCH, WRAP).apply { topMargin = px(8f) })
            }
            val slots = if (ch === Lab.PIC) Lab.picSlots(this) else emptyList()
            for ((name, slot) in slots) {
                val key = Lab.slot(this, slot)
                col.addView(pill("$name：${Scenery.of(key)?.label ?: "曲のジャケット"}", true, 48f) {
                    picChooser(name, key, songs) { k ->
                        Lab.setSlot(this, slot, k)
                        picChanged()
                        redraw()
                    }
                }, lin(MATCH, WRAP).apply { topMargin = px(8f) })
            }
        }
        val changed = Lab.changedCount(this)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(pill(if (changed == 0) "いまは標準のまま" else "全部を元に戻す", changed > 0, 46f) {
            if (changed > 0) {
                Lab.reset(this)
                trying = false
                picChanged()
                toast("標準に戻しました")
                redraw()
            }
        }, lin(0, WRAP, 1f))
        tools.addView(pill("設定をコピー", false, 46f) { copyLab() }, lin(0, WRAP, 1f).apply { marginStart = px(8f) })
        col.addView(tools, lin(MATCH, WRAP).apply { topMargin = px(20f) })

        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(if (ui.jacket) 0x47000000 else ui.surface, pxf(16f))
            setPadding(px(16f), px(12f), px(16f), px(14f))
            addView(tv(12.5f, ui.mute, bold = true).apply { text = "いまの流れ（左が上流、右が下流）" })
            addView(tv(16f, ui.ink, bold = true).apply {
                text = Lab.flow(this@MainActivity)
                setLineSpacing(0f, 1.35f)
            }, lin(MATCH, WRAP).apply { topMargin = px(4f) })
        }, lin(MATCH, WRAP).apply { topMargin = px(12f) })

        val y = labScroll
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
        return scroll
    }

    /** いまの組み合わせを、そのまま貼って渡せる文章にする */
    private fun copyLab() {
        val sb = StringBuilder("BGプレーヤー 開発用の設定（版${Updater.installedVersion(this)}）\n")
        for (ch in Lab.ALL) sb.append("・${ch.title}：${ch.label(this)}${if (ch.changed(this)) "" else "（標準）"}\n")
        sb.append("・${Lab.SKIN.title}：${Lab.SKIN.label(this)}${if (Lab.SKIN.changed(this)) "" else "（標準）"}\n")
        for ((name, slot) in Lab.picSlots(this)) sb.append("・$name：${Scenery.of(Lab.slot(this, slot))?.label ?: "曲のジャケット"}\n")
        sb.append("・再生中の画面：${Prefs.comboStyle(this)}、板の色：${bodies.getOrNull(Prefs.bodyColor(this))?.first ?: "ジャケットに合わせる"}\n")
        sb.append("・流れ：${Lab.flow(this).replace("\n", " ／ ")}\n気になったこと：")
        getSystemService(android.content.ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText("BGプレーヤー", sb.toString()))
        toast("コピーしました。チャットに貼って渡せます")
    }

    private fun buildSettings(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(if (land) 60f else 24f)) }
        scroll.addView(col)
        col.addView(header("設定", null))
        val lab = Lab.changedCount(this)
        col.addView(pill(if (lab == 0) "開発用（動きを試して比べる）" else "開発用：${lab}か所を変更中", false, 48f) {
            labOpen = true
            labScroll = 0
            showTab(Tab.SETTINGS)
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), 0, px(18f), px(4f)) })

        fun section(t: String) = col.addView(tv(13f, ui.mute, bold = true).apply {
            text = t
            setPadding(px(22f), px(14f), px(22f), px(8f))
        })

        section("デザイン")
        val cur = Prefs.look(this)
        var looks = LinearLayout(this)
        listOf(
            Looks.RECORD to "1 レコード", Looks.JACKET to "4 ジャケット色",
            Looks.MIX to "1+4 ミックス", Looks.OVER to "5 ジャケット＋パネル",
            Looks.SCORE to "6 楽譜", Looks.ORBIT to "7 楽譜・円の操作"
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
        // 数が半端なときは、右の空きを埋めて大きさをそろえる
        if (looks.childCount == 1) looks.addView(View(this), lin(0, 1, 1f).apply { marginStart = px(8f) })
        if ((cur == Looks.SCORE || cur == Looks.ORBIT) && !timerOn) scoreButton(col)

        section("タイマー")
        col.addView(Switch(this).apply {
            text = "タイマーを表示する"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = timerOn
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { _, on ->
                Prefs.setTimerOn(this@MainActivity, on)
                if (!on) {
                    // 隠すときは、動いているタイマーも止める（曲はそのまま流し、音量だけ元に戻す）
                    Pomodoro.reset(this@MainActivity)
                    if (TimerService.alive) TimerService.sync(this@MainActivity, TimerService.M_NONE)
                    controller?.let { if (it.volume < 1f) it.volume = 1f }
                }
                recreate()
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), 0, px(18f), 0) })
        col.addView(tv(13f, ui.mute).apply {
            text = "オンのときは、メニューに「タイマー」が出て、「再生中」の画面がタイマーと曲をいっしょに見せる画面になります（見せ方は下で選べます）。オフのときは、今までの再生中の画面です。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(2f), px(22f), px(4f))
        })
        if (timerOn) {
            col.addView(tv(14f, ui.ink, bold = true).apply {
                text = "タイマーと曲の見せ方"
                setPadding(px(22f), px(12f), px(22f), px(6f))
            })
            val curStyle = Prefs.comboStyle(this)
            val styles = listOf(
                "ring" to "リング", "cd" to "CD", "tape" to "カセット", "split" to "分割", "score" to "楽譜", Looks.ORBIT to "楽譜・円の操作"
            )
            var chips = LinearLayout(this)
            styles.forEachIndexed { i, (key, label) ->
                if (i % 3 == 0) {
                    chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16f), 0, px(16f), px(6f)) }
                    col.addView(chips)
                }
                val on = curStyle == key
                chips.addView(tv(13f, if (on) ui.onAccent else ui.ink, bold = true).apply {
                    text = label
                    maxLines = 1
                    gravity = Gravity.CENTER
                    minHeight = px(44f)
                    background = pressable(roundRect(if (on) ui.accent else 0, pxf(22f), px(1f), if (on) ui.accent else ui.line), pxf(22f))
                    contentDescription = label + if (on) "（使用中）" else "に切り替え"
                    setOnClickListener {
                        if (!on) {
                            Prefs.setComboStyle(this@MainActivity, key)
                            showTab(Tab.SETTINGS)
                        }
                    }
                }, lin(0, WRAP, 1f).apply { if (i % 3 > 0) marginStart = px(6f) })
            }
            if (curStyle == "score" || curStyle == Looks.ORBIT) scoreButton(col)
            if (curStyle == "split") {
                // 分割の本体の色
                val curBody = Prefs.bodyColor(this)
                val colors = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16f), px(10f), px(16f), 0); gravity = Gravity.CENTER_VERTICAL }
                colors.addView(tv(13f, ui.mute).apply { text = "本体の色" }, lin(WRAP, WRAP).apply { marginEnd = px(10f) })
                val autoOn = curBody < 0
                colors.addView(tv(12f, if (autoOn) ui.onAccent else ui.ink, bold = true).apply {
                    text = "ジャケット"
                    gravity = Gravity.CENTER
                    setPadding(px(10f), 0, px(10f), 0)
                    background = pressable(roundRect(if (autoOn) ui.accent else 0, pxf(20f), px(1f), if (autoOn) ui.accent else ui.line), pxf(20f))
                    contentDescription = "ジャケットの色に合わせる" + if (autoOn) "（使用中）" else ""
                    setOnClickListener {
                        if (!autoOn) {
                            Prefs.setBodyColor(this@MainActivity, -1)
                            showTab(Tab.SETTINGS)
                        }
                    }
                }, lin(WRAP, px(40f)).apply { marginEnd = px(8f) })
                col.addView(colors)
                // 色の丸は次の行に（狭い画面でもはみ出したら横にすべらせられる）
                val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16f), px(8f), px(16f), 0) }
                bodies.forEachIndexed { i, (name, bodyC, _) ->
                    val on = i == curBody
                    dots.addView(View(this).apply {
                        background = pressableOval(android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(bodyC)
                            setStroke(px(if (on) 3f else 1f), if (on) ui.accent else ui.line)
                        })
                        contentDescription = name + if (on) "（使用中）" else "に切り替え"
                        setOnClickListener {
                            if (!on) {
                                Prefs.setBodyColor(this@MainActivity, i)
                                showTab(Tab.SETTINGS)
                            }
                        }
                    }, lin(px(38f), px(38f)).apply { if (i > 0) marginStart = px(8f) })
                }
                col.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(dots)
                })
            }
            // 作業中・休憩中のタイマーの色
            listOf(true to "作業の色", false to "休憩の色").forEach { (work, label) ->
                val cur = if (work) Prefs.workColor(this) else Prefs.breakColor(this)
                col.addView(tv(13f, ui.mute).apply { text = label; setPadding(px(22f), px(12f), px(22f), 0) })
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(16f), px(6f), px(16f), 0) }
                phaseColors.forEachIndexed { i, (name, col2) ->
                    val on = i == cur
                    line.addView(View(this).apply {
                        background = pressableOval(android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(col2)
                            setStroke(px(if (on) 3f else 1f), if (on) ui.ink else ui.line)
                        })
                        contentDescription = "$label：$name" + if (on) "（使用中）" else ""
                        setOnClickListener {
                            if (!on) {
                                if (work) Prefs.setWorkColor(this@MainActivity, i) else Prefs.setBreakColor(this@MainActivity, i)
                                showTab(Tab.SETTINGS)
                            }
                        }
                    }, lin(px(34f), px(34f)).apply { if (i > 0) marginStart = px(8f) })
                }
                col.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(line)
                })
            }
            col.addView(tv(13f, ui.mute).apply {
                text = when (curStyle) {
                    "cd" -> "CD：ふたの中で、今の曲のジャケットを刷ったCDが回ります。手前の液晶に曲の番号と残り時間。"
                    "tape" -> "カセット：ラベルが今の曲のジャケット。左のリールのテープが残り時間で、休憩中はB面。上の銀色のキーは押し込まれます。横向きでは、触るまでカセットだけを表示します。"
                    "split" -> "分割：1枚の板に、題名・ジャケット・再生・タイマー・進み具合の目盛り。板の色はふだんジャケットに合わせて変わります。プレイリストに風景の絵を付けると、その絵の色が優先されます。タイマーの数字と目盛りの色で、作業中か休憩中かがわかります。数字をタップするとタイマー画面へ。"
                    Looks.ORBIT -> "楽譜・円の操作：音に合わせて伸び縮みする楽譜のまわりに、ボタンも円に沿って並びます。線の形や色は「楽譜」とは別に覚えます。ジャケットのふちの細い輪がタイマーの残り時間です。"
                    "score" -> "楽譜：ジャケットのまわりの線が、流れている音に合わせて伸び縮みします。内側の輪が低い音、外側が高い音。線の色はジャケットから選びます。ジャケットのふちの細い輪がタイマーの残り時間です。"
                    else -> "リング：外の輪がタイマーの残り時間、盤のまわりの白い点が曲の進み具合です。"
                } + "\nタイマーと曲は連動しています。再生ボタンや絵・ジャケットをタップすると、タイマーと曲がいっしょに始まり、いっしょに止まります。"
                setLineSpacing(0f, 1.4f)
                setPadding(px(22f), px(6f), px(22f), px(4f))
            })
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

        col.addView(Switch(this).apply {
            text = "画面の向きがロックされていても、このアプリは回転する"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.freeRotate(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { b, on ->
                Prefs.setFreeRotate(this@MainActivity, on)
                (b as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
                applyRotate()
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })

        col.addView(Switch(this).apply {
            text = "ジャケットの余白を切り、横長の絵はまわりをぼかして正方形にする"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.fitJacket(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { b, on ->
                Prefs.setFitJacket(this@MainActivity, on)
                (b as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
                reloadJackets()
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })
        col.addView(tv(13f, ui.mute).apply {
            text = "見分けが外れた曲は、ジャケットか曲を長押しして「ジャケット」から、曲ごとに直せます。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(2f), px(22f), px(4f))
        })

        col.addView(Switch(this).apply {
            text = "メニューに「ホーム」（最近聴いた曲やアルバムの棚）を出す"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.homeTab(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { _, on ->
                Prefs.setHomeTab(this@MainActivity, on)
                recreate()
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })

        col.addView(Switch(this).apply {
            text = "シークバーの下に秒数（今の位置・曲の長さ）を出す"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.seekTimes(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { b, on ->
                Prefs.setSeekTimes(this@MainActivity, on)
                (b as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })

        // 画面を消さない（アプリを開いている間だけ）
        col.addView(tv(14f, ui.ink, bold = true).apply {
            text = "画面を自動で消さない"
            setPadding(px(22f), px(14f), px(22f), px(6f))
        })
        val curKeep = Prefs.keepOn(this)
        val keepRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16f), 0, px(16f), px(4f)) }
        listOf("off" to "オフ", "always" to "いつも", "charging" to "充電中", "timer" to "タイマー中").forEachIndexed { i, (key, label) ->
            val on = curKeep == key
            keepRow.addView(tv(13.5f, if (on) ui.onAccent else ui.ink, bold = true).apply {
                text = label
                gravity = Gravity.CENTER
                minHeight = px(44f)
                maxLines = 1
                background = pressable(roundRect(if (on) ui.accent else 0, pxf(22f), px(1f), if (on) ui.accent else ui.line), pxf(22f))
                contentDescription = "画面を消さない：$label" + if (on) "（使用中）" else ""
                setOnClickListener {
                    if (!on) {
                        Prefs.setKeepOn(this@MainActivity, key)
                        screenTicks = 0
                        applyScreen()
                        showTab(Tab.SETTINGS)
                    }
                }
            }, lin(0, WRAP, 1f).apply { if (i > 0) marginStart = px(6f) })
        }
        col.addView(keepRow)
        col.addView(tv(13f, ui.mute).apply {
            text = "BGプレーヤーを開いている間だけ、画面がつけっぱなしになります。ほかのアプリに切り替えたり電源ボタンを押したりすると、いつもどおり消えます。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(4f), px(22f), px(4f))
        })

        // 明るさ（アプリを開いている間だけ）
        val curB = Prefs.brightness(this)
        val bText = tv(13f, ui.mute)
        fun showB(v: Int) { bText.text = if (v < 0) "端末の明るさのまま" else "明るさ ${v}%" }
        showB(curB)
        val bar = SeekBar(this).apply {
            max = 95
            progress = (if (curB < 0) 50 else curB) - 5
            isEnabled = curB >= 0
            alpha = if (curB >= 0) 1f else 0.4f
            progressTintList = ColorStateList.valueOf(ui.accent)
            thumbTintList = ColorStateList.valueOf(ui.accent)
            contentDescription = "アプリを開いている間の画面の明るさ"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    Prefs.setBrightness(this@MainActivity, v + 5)
                    showB(v + 5)
                    applyScreen()
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        col.addView(Switch(this).apply {
            text = "アプリの明るさを自分で決める"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = curB >= 0
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { sw2, on ->
                (sw2 as Switch).thumbTintList = ColorStateList.valueOf(if (on) ui.accent else 0xFFDDDDDD.toInt())
                val v = if (on) bar.progress + 5 else -1
                Prefs.setBrightness(this@MainActivity, v)
                bar.isEnabled = on
                bar.alpha = if (on) 1f else 0.4f
                showB(v)
                applyScreen()
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })
        col.addView(bar, lin(MATCH, px(40f)).apply { setMargins(px(10f), 0, px(10f), 0) })
        col.addView(bText.apply { setPadding(px(22f), 0, px(22f), px(4f)) })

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
        val overlayOk = android.provider.Settings.canDrawOverlays(this)
        col.addView(Switch(this).apply {
            text = "ロック画面を、分割の再生中画面にする"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = Prefs.lockAuto(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { _, on ->
                Prefs.setLockAuto(this@MainActivity, on)
                if (on && !overlayOk) askOverlay()
                showTab(Tab.SETTINGS)
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })
        col.addView(tv(13f, ui.mute).apply {
            text = "曲かタイマーが動いているときに画面を消すと、次に画面をつけたとき、ロック画面の代わりに分割の画面が出ます。ロックを解除しなくても操作できます。「^」か戻る操作で、いつものロック画面・解除に進みます。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(2f), px(22f), px(6f))
        })
        if (Prefs.lockAuto(this) && !overlayOk) {
            col.addView(pill("「他のアプリの上に重ねて表示」を許可する", true, 48f) { askOverlay() },
                lin(MATCH, WRAP).apply { setMargins(px(18f), px(2f), px(18f), px(6f)) })
            col.addView(tv(13f, ui.mute).apply {
                text = "この許可がないと、ほかのアプリを使っているときに画面を消した場合は出せません。開いた一覧で「BGプレーヤー」を選んでオンにしてください。"
                setLineSpacing(0f, 1.4f)
                setPadding(px(22f), 0, px(22f), px(6f))
            })
        }
        col.addView(pill("ロック画面の見た目を試す", false, 48f) {
            startActivity(Intent(this, LockPlayerActivity::class.java).putExtra(LockPlayerActivity.EXTRA_KEEP, true))
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })

        section("電源を入れたらBGプレーヤー")
        val homeOn = HomeMode.enabled(this)
        val homeDefault = homeOn && HomeMode.isDefault(this)
        col.addView(Switch(this).apply {
            text = "BGプレーヤーを、このスマホのホーム画面にする"
            textSize = 15f
            setTextColor(ui.ink)
            isChecked = homeOn
            thumbTintList = ColorStateList.valueOf(if (isChecked) ui.accent else 0xFFDDDDDD.toInt())
            trackTintList = ColorStateList.valueOf(if (ui.jacket) 0x66FFFFFF else 0xFF4A4650.toInt())
            setPadding(px(4f), px(8f), px(4f), px(8f))
            setOnCheckedChangeListener { _, on ->
                HomeMode.set(this@MainActivity, on)
                if (on) chooseHome()
                showTab(Tab.SETTINGS)
            }
        }, lin(MATCH, WRAP).apply { setMargins(px(18f), 0, px(18f), 0) })
        col.addView(tv(13f, ui.mute).apply {
            text = "電源を入れたときやホームボタンを押したときに、BGプレーヤーが出ます。画面ロックを「なし」にすると、画面をつけた瞬間に出ます。オフにすれば、元のホーム画面に戻ります。"
            setLineSpacing(0f, 1.4f)
            setPadding(px(22f), px(2f), px(22f), px(6f))
        })
        if (homeOn && !homeDefault) {
            col.addView(pill("ホームアプリに「BGプレーヤー」を選ぶ", true, 48f) { chooseHome() },
                lin(MATCH, WRAP).apply { setMargins(px(18f), px(2f), px(18f), px(6f)) })
        }
        if (homeOn) {
            col.addView(pill("画面ロックの設定を開く", false, 48f) { openSettings(android.provider.Settings.ACTION_SECURITY_SETTINGS) },
                lin(MATCH, WRAP).apply { setMargins(px(18f), px(4f), px(18f), 0) })
        }
        col.addView(pill("ほかのアプリを開く", false, 48f) { otherApps() },
            lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })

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
        col.addView(pill("変更点を見る", false, 44f) { showNotes() },
            lin(WRAP, WRAP).apply { setMargins(px(18f), px(8f), px(18f), 0) })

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

    private fun scoreButton(col: LinearLayout) = col.addView(pill("楽譜の形・動き・色を変える", false, 48f) {
        scoreOpen = true
        showTab(Tab.SETTINGS)
    }, lin(MATCH, WRAP).apply { setMargins(px(18f), px(8f), px(18f), px(4f)) })

    /** 設定の中の「楽譜の形・動き・色」：上の絵を見ながら、下のつまみ（ScoreOpts）を変える */
    private fun buildScoreSettings(): View {
        val pic = ScoreView(this).apply {
            contentDescription = "楽譜の絵の見本。タップで再生・一時停止"
            setOnClickListener { togglePlay() }
        }
        fuseView = pic
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18f), px(4f), px(18f), px(if (land) 60f else 24f))
        }
        val scroll = ScrollView(this).apply { addView(col) }

        fun chips(names: List<String>, on: (Int) -> Boolean, label: String, pick: (Int) -> Unit) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            var picked: View? = null
            names.forEachIndexed { i, n ->
                val sel = on(i)
                val v = tv(14f, if (sel) ui.onAccent else ui.ink, bold = true).apply {
                    text = n
                    gravity = Gravity.CENTER
                    minHeight = px(44f)
                    setPadding(px(14f), 0, px(14f), 0)
                    background = pressable(roundRect(if (sel) ui.accent else 0, pxf(22f), px(1f), if (sel) ui.accent else ui.line), pxf(22f))
                    contentDescription = "$label：$n" + if (sel) "（使用中）" else ""
                    setOnClickListener { if (!sel) pick(i) }
                }
                if (sel) picked = v
                row.addView(v, lin(WRAP, WRAP).apply { if (i > 0) marginStart = px(8f) })
            }
            val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
            col.addView(hs, lin(MATCH, WRAP).apply { topMargin = px(6f) })
            // 選んでいるものが右の外に隠れていたら、見える所まで動かす
            picked?.let { p -> hs.post { hs.scrollTo((p.left - px(40f)).coerceAtLeast(0), 0) } }
        }

        fun fill() {
            val y = scroll.scrollY
            col.removeAllViews()
            fun changed() {
                pic.reload()
                updateQueueRing(controller)
                fill()
            }
            col.addView(tv(14f, ui.mute).apply {
                text = "← 設定"
                minHeight = px(44f)
                gravity = Gravity.CENTER_VERTICAL
                background = pressable(null, pxf(12f))
                setOnClickListener { scoreOpen = false; showTab(Tab.SETTINGS) }
            })
            col.addView(tv(13f, ui.mute, bold = true).apply { text = "できあいの組み合わせ" })
            chips(ScoreOpts.PRESETS.map { it.first }, { ScoreOpts.isPreset(this, ScoreOpts.PRESETS[it].second) }, "組み合わせ") {
                ScoreOpts.apply(this, ScoreOpts.PRESETS[it].second)
                changed()
            }
            for ((part, knobs) in ScoreOpts.PARTS) {
                col.addView(tv(20f, ui.ink, black = true).apply { text = part }, lin(MATCH, WRAP).apply { topMargin = px(24f) })
                for (k in knobs) {
                    if (!ScoreOpts.shown(this, k)) continue
                    val now = k.get(this)
                    val name = tv(14f, ui.ink, bold = true)
                    fun show(v: Int) { name.text = if (k.names.isEmpty()) "${k.label}　${k.text(v)}" else k.label }
                    show(now)
                    col.addView(name, lin(MATCH, WRAP).apply { topMargin = px(14f) })
                    if (k.names.isNotEmpty()) {
                        chips(k.names, { it == now }, k.label) { k.set(this, it); changed() }
                        k.notes.getOrNull(now)?.let { n ->
                            col.addView(tv(13f, ui.mute).apply { text = n; setLineSpacing(0f, 1.35f) }, lin(MATCH, WRAP).apply { topMargin = px(6f) })
                        }
                    } else col.addView(SeekBar(this).apply {
                        max = (k.max - k.min) / k.step
                        progress = (now - k.min) / k.step
                        progressTintList = ColorStateList.valueOf(ui.accent)
                        progressBackgroundTintList = ColorStateList.valueOf(ui.track)
                        thumbTintList = ColorStateList.valueOf(ui.accent)
                        contentDescription = k.label
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                                if (!fromUser) return
                                val v = k.min + p * k.step
                                k.set(this@MainActivity, v)
                                show(v)
                                pic.reload()
                            }
                            override fun onStartTrackingTouch(s: SeekBar) {}
                            override fun onStopTrackingTouch(s: SeekBar) {}
                        })
                    }, lin(MATCH, px(44f)))
                }
            }
            col.addView(pill("設定をコピー", false, 46f) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("BGプレーヤー", ScoreOpts.describe(this)))
                toast("コピーしました。チャットに貼って渡せます")
            }, lin(MATCH, WRAP).apply { topMargin = px(24f) })
            scroll.post { scroll.scrollTo(0, y) }
        }
        fill()
        return LinearLayout(this).apply {
            setBackgroundColor(ScoreColors.PAPER)
            if (land) {
                orientation = LinearLayout.HORIZONTAL
                addView(pic, lin(0, MATCH, 1f).apply { setMargins(px(8f), px(8f), 0, px(8f)) })
                addView(scroll, lin(0, MATCH, 1.1f))
            } else {
                orientation = LinearLayout.VERTICAL
                addView(pic, lin(MATCH, 0, 0.8f).apply { topMargin = px(8f) })
                addView(scroll, lin(MATCH, 0, 1f))
            }
        }
    }

    /** 設定画面のデザイン見本 */
    private inner class LookPreview(private val key: String) : View(this@MainActivity) {
        private val jacket = key != Looks.RECORD && key != Looks.SCORE && key != Looks.ORBIT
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
            } else if (key == Looks.ORBIT) {
                // 丸いジャケット・広がる円・円に沿って並ぶボタン
                p.color = ScoreColors.PAPER
                c.drawRoundRect(r, pxf(12f), pxf(12f), p)
                val cx = w / 2
                val cy = h * 0.4f
                val rr = h * 0.15f
                c.save()
                c.clipPath(android.graphics.Path().apply { addCircle(cx, cy, rr, android.graphics.Path.Direction.CW) })
                c.drawBitmap(Art.scene(0, 256), null, RectF(cx - rr, cy - rr, cx + rr, cy + rr), p)
                c.restore()
                p.style = Paint.Style.STROKE
                p.strokeWidth = pxf(1.2f)
                for ((i, col) in intArrayOf(0xFFFF8A5C.toInt(), 0xFF3FB3B8.toInt(), 0xFFF6C89A.toInt()).withIndex()) {
                    p.color = col
                    c.drawCircle(cx, cy, rr * (1.3f + 0.35f * i), p)
                }
                p.color = 0xFFF3F0E8.toInt()
                for (i in -2..2) {
                    val a = Math.toRadians(90.0 - i * 26)
                    val far = rr * 2.95f
                    p.style = if (i == 0) Paint.Style.STROKE else Paint.Style.FILL
                    c.drawCircle(cx + far * Math.cos(a).toFloat(), cy + far * Math.sin(a).toFloat(), pxf(if (i == 0) 7f else 2.4f), p)
                }
                p.style = Paint.Style.FILL
            } else if (key == Looks.SCORE) {
                // 黒い紙・丸いジャケット・まわりの線
                p.color = ScoreColors.PAPER
                c.drawRoundRect(r, pxf(12f), pxf(12f), p)
                val cx = w / 2
                val cy = h / 2
                val rr = h * 0.2f
                c.save()
                c.clipPath(android.graphics.Path().apply { addCircle(cx, cy, rr, android.graphics.Path.Direction.CW) })
                c.drawBitmap(Art.scene(0, 256), null, RectF(cx - rr, cy - rr, cx + rr, cy + rr), p)
                c.restore()
                p.strokeWidth = pxf(1.2f)
                val cols = intArrayOf(0xFFF6C89A.toInt(), 0xFFFF8A5C.toInt(), 0xFF3FB3B8.toInt())
                var px0 = 0f
                var py0 = 0f
                for (i in 0..30) {
                    val a = i / 30f * 6.2832f
                    val k = i % 30
                    val out = rr * (1.45f + 0.55f * Math.abs(Math.sin(k * 1.7) * Math.cos(k * 0.6)).toFloat())
                    val x = cx + Math.cos(a.toDouble()).toFloat() * out
                    val y = cy + Math.sin(a.toDouble()).toFloat() * out
                    p.color = cols[k * 7 % 3]
                    c.drawLine(cx + Math.cos(a.toDouble()).toFloat() * rr * 1.18f, cy + Math.sin(a.toDouble()).toFloat() * rr * 1.18f, x, y, p)
                    c.drawCircle(x, y, pxf(1.8f), p)
                    if (i > 0) c.drawLine(px0, py0, x, y, p)
                    px0 = x
                    py0 = y
                }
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

    /** ホームアプリを選ぶ、スマホ側の設定画面を開く */
    private fun chooseHome() {
        overlayAsked = true // 戻ってきたら、設定の表示を新しくする
        toast("「BGプレーヤー」を選んでください")
        openSettings(android.provider.Settings.ACTION_HOME_SETTINGS)
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (e: Exception) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            } catch (e: Exception) {
                toast("設定を開けませんでした")
            }
        }
    }

    /** ホーム画面をBGプレーヤーにしていても、ほかのアプリを開けるようにする一覧 */
    private fun otherApps() {
        Thread {
            val apps = HomeMode.apps(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                dialog().setTitle("ほかのアプリ")
                    .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                        try {
                            startActivity(apps[i].second)
                        } catch (e: Exception) {
                            toast("開けませんでした")
                        }
                    }
                    .setNegativeButton("閉じる", null)
                    .show()
            }
        }.start()
    }

    /** ロック画面に自動で出すための許可（ほかのアプリの上に重ねて表示）の設定画面を開く */
    private fun askOverlay() {
        overlayAsked = true
        try {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("設定 → アプリ → 特別なアプリアクセス →「他のアプリの上に重ねて表示」で許可してください")
        }
    }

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
            // 変更点が取れなくても、更新はいつもどおりできる
            val notes = if (latest != null && latest > now) Updater.latestNotes()?.let { Updater.notesBetween(it, now, latest) }.orEmpty() else ""
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when {
                    latest == null -> toast("確認できませんでした。インターネットにつながっているか確かめてください")
                    latest <= now -> dialog().setTitle("最新版です").setMessage("いまの版（$now）が最新です。").setPositiveButton("OK", null).show()
                    else -> dialog().setTitle("新しい版があります")
                        .setMessage("いまの版：$now\n新しい版：$latest\n\nダウンロードしてインストールしますか？プレイリストや設定はそのまま残ります。" +
                            if (notes.isEmpty()) "" else "\n\n【変更点】\n\n$notes")
                        .setPositiveButton("更新する") { _, _ -> startUpdate() }
                        .setNegativeButton("あとで", null)
                        .show()
                }
            }
        }.start()
    }

    /** これまでの変更点（アプリに入っている変更メモ）を出す。インターネットは使わない */
    private fun showNotes() {
        val text = Updater.bundledNotes(this)?.let { Updater.allNotes(it) }.orEmpty()
        dialog().setTitle("変更点")
            .setMessage(text.ifEmpty { "変更点を読み込めませんでした" })
            .setPositiveButton("閉じる", null)
            .show()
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
            val np = Playlist(PlaylistStore.nextId(lists), name, im.songs.distinctBy { it.id }.map { Entry(it.id, it.key) }.toMutableList(), im.pic)
            lists.add(np)
            missing += im.missing
        }
        savePlaylists()
        toast("${got.size}件読み込みました" + if (missing > 0) "（見つからない曲 ${missing}曲）" else "")
        if (tab == Tab.SONGS && songsMode == 1) {
            ls = LS.HOME
            showLists()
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
        updateQueueRing(c)
        preloadNear()
        val id = c?.currentMediaItem?.mediaId
        if (id != lastMediaId) {
            lastMediaId = id
            listAdapter?.notifyDataSetChanged()
        }
        onTick()
    }

    /** 楽譜の「プレイリストの輪」に、流す順（シャッフル中はその順）の曲の長さを渡す */
    private fun updateQueueRing(c: Player?) {
        val v = fuseView as? ScoreView ?: return
        if (c == null || !v.wantsQueue) return
        val t = c.currentTimeline
        val lens = ArrayList<Float>(t.windowCount)
        var at = 0
        var i = t.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i >= 0 && lens.size < t.windowCount) {
            if (i == c.currentMediaItemIndex) at = lens.size
            lens.add((c.getMediaItemAt(i).mediaId.toLongOrNull()?.let { byId[it] }?.durationMs ?: 180_000L) / 1000f)
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        v.queue = lens.toFloatArray()
        v.queueAt = at
    }

    override fun onTick() {
        keepBarsHidden()
        applyScreen()
        refreshTimer()
        if (tab == Tab.NOW && timerOn) refreshNowTimer()
        val c = controller ?: return
        // タイマーが作業と休憩のプレイリストを切り替えたときや、絵を選び直したときに追いつく
        if (currentPic() !== shownPic) updateArt(c)
        val dur = c.duration
        val pos = c.currentPosition
        val frac = if (dur > 0) pos.toFloat() / dur else 0f
        if (!dragging) {
            seek?.progress = (frac * 1000).toInt()
            tCur?.text = fmtMs(pos)
        }
        tDur?.text = fmtMs(dur)
        turntable?.progress = frac
        fuseView?.songFrac = frac
        (seek as? SkinSeek)?.listen(fuseView?.title ?: "", c.isPlaying)
        if (miniBox.visibility == View.VISIBLE) miniBar.progress = (frac * 1000).toInt()
        comboBar?.progress = (frac * 1000).toInt()
    }

    /**
     * 全画面表示のときに、時計・電池やホームボタンが出たままになっていたら、3秒後に隠し直す。
     * （端末によっては、通知を引き出したあとなどに戻らないことがあるため）
     */
    private fun keepBarsHidden() {
        if (!Prefs.immersive(this) || !hasWindowFocus()) { barsSince = 0L; return }
        val ins = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView) ?: return
        val shown = ins.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars()) ||
            ins.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        if (!shown) { barsSince = 0L; return }
        val now = android.os.SystemClock.uptimeMillis()
        if (barsSince == 0L) barsSince = now
        else if (now - barsSince > 3000) {
            barsSince = 0L
            applyImmersive(this)
        }
    }

    override fun onResume() {
        super.onResume()
        applyRotate()
        applyImmersive(this)
        screenTicks = 0
        applyScreen()
        // 許可の画面から戻ってきたら、設定の表示を新しくする
        if (overlayAsked) {
            overlayAsked = false
            if (tab == Tab.SETTINGS) showTab(Tab.SETTINGS)
        }
    }

    /**
     * アプリを開いている間の「画面を消さない」と「明るさ」を反映する。
     * 充電中かどうかは5秒ごとに確かめる（電池の状態は、届いている最新の知らせを読むだけで軽い）。
     */
    private fun applyScreen() {
        val mode = Prefs.keepOn(this)
        if (mode == "charging" && screenTicks % 10 == 0) {
            val st = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            charging = (st?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        }
        screenTicks++
        val on = when (mode) {
            "always" -> !lockMode // ロック画面の上では、いつもどおり消える（充電中だけの設定は、ロック画面でも効く）
            "charging" -> charging
            "timer" -> !lockMode && Pomodoro.running
            else -> false
        }
        if (on != keepShown) {
            keepShown = on
            if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val b = Prefs.brightness(this)
        val want = if (b < 0) android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else b.coerceIn(5, 100) / 100f
        val lp = window.attributes
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want
            window.attributes = lp
        }
    }

    override fun onDestroy() {
        if (observing) contentResolver.unregisterContentObserver(observer)
        main.removeCallbacks(reloadTask)
        main.removeCallbacks(disarm)
        main.removeCallbacks(hideBar)
        main.removeCallbacks(tapeHide)
        main.removeCallbacks(hushHide)
        super.onDestroy()
    }

    companion object {
        /** いま使っている本体の画面（ロック画面版は含めない） */
        private var current: java.lang.ref.WeakReference<MainActivity>? = null
        private const val NORMAL = 0
        private const val PICK = 1
        private const val DETAIL = 2
        private const val REQ_EXPORT = 10
        private const val REQ_IMPORT = 11
    }
}
