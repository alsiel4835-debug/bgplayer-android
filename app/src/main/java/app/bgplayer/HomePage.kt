package app.bgplayer

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView

/** ホームから画面の本体（MainActivity）に頼むこと */
interface HomeHost {
    val homeSongs: List<Song>
    val homeLists: List<Playlist>
    val homeById: Map<Long, Song>
    val homeMessage: String
    val playingId: String?
    fun homePlay(items: List<Song>, index: Int, name: String)
    fun homeOpenList(p: Playlist)
    fun homeAddTo(s: Song)
    /** 中身を作り直して出し直す */
    fun homeShow()
}

/**
 * 「ホーム」のページ。自分で選んだ棚（最近聴いた曲、アルバムなど）を縦に並べる。
 * 棚の種類・順番・見せ方・数は「編集」で変える（HomeShelf）。
 */
class HomePage(private val a: Activity, private val host: HomeHost) {
    /** 開いている奥のページ。"edit"／"more:種類"／"group:種類:番号" を積む */
    val stack = ArrayList<String>()
    private var groupName = "" // 開いているアルバムやアーティストの名前
    private var opened = "" // 編集で開いている棚
    private val scrolls = HashMap<String, Int>()
    private lateinit var ui: Colors
    private var land = false
    /** 背景（ぼかしたジャケット）を入れる絵。なければ null */
    var back: ImageView? = null
        private set
    var adapter: BaseAdapter? = null
        private set

    private fun px(v: Float) = a.px(v)
    private val here get() = stack.lastOrNull() ?: ""

    fun goBack(): Boolean {
        if (stack.isEmpty()) return false
        scrolls.remove(here)
        stack.removeAt(stack.size - 1)
        host.homeShow()
        return true
    }

    private fun go(to: String) {
        stack += to
        host.homeShow()
    }

    fun build(colors: Colors, landscape: Boolean): View {
        ui = colors
        land = landscape
        back = null
        adapter = null
        val root = FrameLayout(a)
        if (!ui.jacket && Prefs.homeBlur(a)) {
            val b = ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            back = b
            root.addView(b, FrameLayout.LayoutParams(MATCH, MATCH))
            // 下へ行くほど地の色に溶かす。字が読めるよう、全体にもうすく重ねる
            val c = ui.bg and 0xFFFFFF
            root.addView(View(a).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(c or (0xC0 shl 24), c or (0xD8 shl 24), ui.bg))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val at = here
        val page = when {
            at == "edit" -> buildEdit()
            at.startsWith("more:") -> buildMore(at.substring(5))
            at.startsWith("group:") -> buildGroup(at.substring(6).substringBefore(":"), at.substring(6).substringAfter(":"))
            else -> buildMain()
        }
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        return root
    }

    // ───────── 部品

    private fun tv(size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun one(t: TextView) = t.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    private fun icon(i: Icon, color: Int, desc: String, click: () -> Unit) = ImageView(a).apply {
        setImageDrawable(IconDrawable(i, color))
        setPadding(px(12f), px(12f), px(12f), px(12f))
        background = pressableOval(null)
        contentDescription = desc
        setOnClickListener { click() }
        layoutParams = lin(px(44f), px(44f))
    }

    private fun pill(label: String, on: Boolean, click: () -> Unit) = one(tv(13f, if (on) ui.onAccent else ui.ink, bold = on)).apply {
        text = label
        gravity = Gravity.CENTER
        minHeight = px(44f)
        setPadding(px(8f), 0, px(8f), 0)
        background = pressable(roundRect(if (on) ui.accent else 0, a.pxf(22f), px(1f), if (on) ui.accent else if (ui.jacket) 0x80FFFFFF.toInt() else 0xFF4A4650.toInt()), a.pxf(22f))
        setOnClickListener { click() }
    }

    private fun note(s: String) = tv(13f, ui.mute).apply {
        text = s
        setLineSpacing(0f, 1.4f)
        setPadding(px(20f), px(2f), px(20f), px(10f))
    }

    /** 四角い絵（アーティストは丸）。プレイリストは風景の絵か、4曲のジャケット */
    private fun cover(i: ShelfItem): View {
        val r = if (i.group.startsWith("p")) ovalOutline else roundOutline(a.pxf(10f))
        if (i.list != null) {
            val pic = Scenery.of(i.list.pic)
            if (pic == null) return MosaicView(a, false).apply { set(i.songs); clipToOutline = true; outlineProvider = r }
            return SquareImage(a).apply { setImageBitmap(pic.bitmap(300)); clipToOutline = true; outlineProvider = r }
        }
        return SquareImage(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = r
            // 丸く出すアーティストは、真ん中を大きく
            fill(this, i.songs[0], if (i.group.startsWith("p")) Art.RAW else Art.COVER)
        }
    }

    private fun fill(v: ImageView, s: Song, shape: Int) {
        v.tag = s.id
        v.setImageBitmap(Art.scene(sceneIndex(s.title), 128))
        Art.thumb(a, s, shape) { b -> if (b != null && v.tag == s.id) v.setImageBitmap(b) }
    }

    private fun items(s: Shelf) =
        HomeShelf.items(s, host.homeSongs, host.homeLists, host.homeById, PlayLog.all(a), System.currentTimeMillis())

    private fun tap(s: Shelf, all: List<ShelfItem>, at: Int) {
        val i = all[at]
        if (i.list != null) host.homeOpenList(i.list)
        else if (i.group.isNotEmpty()) go("group:${s.kind}:${i.group}")
        else host.homePlay(all.map { it.songs[0] }, at, if (here.startsWith("group:")) groupName else HomeShelf.name(s.kind))
    }

    private fun wire(v: View, s: Shelf, all: List<ShelfItem>, at: Int) {
        val i = all[at]
        v.contentDescription = "${i.title}、${i.sub}"
        v.setOnClickListener { tap(s, all, at) }
        if (i.group.isEmpty()) v.setOnLongClickListener { host.homeAddTo(i.songs[0]); true }
    }

    // ───────── ホーム

    private fun buildMain(): View {
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(if (land) 60f else 20f)) }
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(20f), px(14f), px(12f), px(2f)) }
        head.addView(tv(28f, ui.ink).apply { text = "ホーム"; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL) }, lin(0, WRAP, 1f))
        head.addView(one(tv(14f, ui.accent, bold = true)).apply {
            text = "編集"
            gravity = Gravity.CENTER
            setPadding(px(14f), 0, px(14f), 0)
            background = pressable(null, a.pxf(22f))
            contentDescription = "ホームの棚を編集"
            setOnClickListener { go("edit") }
        }, lin(WRAP, px(44f)))
        col.addView(head)
        if (host.homeSongs.isEmpty()) {
            col.addView(note(host.homeMessage))
            return scroll(col)
        }
        val shelves = HomeShelf.load(a).filter { it.on }
        if (shelves.isEmpty()) col.addView(note("出す棚がありません。右上の「編集」で選べます。"))
        for (s in shelves) addShelf(col, s)
        return scroll(col)
    }

    private fun addShelf(col: LinearLayout, s: Shelf) {
        val all = items(s).filter { it.list != null || it.songs.isNotEmpty() }
        val title = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(20f), px(8f), px(12f), 0) }
        title.addView(one(tv(18f, ui.ink, bold = true)).apply { text = HomeShelf.name(s.kind) }, lin(0, WRAP, 1f))
        if (all.size > s.count) title.addView(tv(13f, ui.mute).apply {
            text = "すべて見る ›"
            gravity = Gravity.CENTER
            setPadding(px(8f), 0, px(8f), 0)
            background = pressable(null, a.pxf(22f))
            contentDescription = "${HomeShelf.name(s.kind)}をすべて見る"
            setOnClickListener { go("more:${s.kind}") }
        }, lin(WRAP, MATCH))
        col.addView(title, lin(MATCH, px(52f)))
        if (all.isEmpty()) {
            col.addView(note(HomeShelf.KINDS[s.kind]!!.second))
            return
        }
        val n = minOf(s.count, all.size)
        when (s.look) {
            HomeShelf.ROWS -> {
                // 横向きは2列
                val cols = if (land) 2 else 1
                rows(col, n, cols, 8f, 0f) { at -> row(all[at]).also { wire(it, s, all, at) } }
            }
            HomeShelf.GRID -> rows(col, n, if (land) 6 else 3, 14f, 12f) { at -> card(all[at], false).also { wire(it, s, all, at) } }
            else -> {
                val big = s.look == HomeShelf.BIG
                val line = LinearLayout(a).apply { setPadding(px(14f), 0, px(14f), 0) }
                for (at in 0 until n) line.addView(card(all[at], big).also { wire(it, s, all, at) }, lin(px(if (big) 156f else 108f), WRAP))
                col.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(line) })
            }
        }
    }

    private fun rows(col: LinearLayout, n: Int, cols: Int, side: Float, gap: Float, make: (Int) -> View) {
        for (i in 0 until n step cols) {
            val r = LinearLayout(a)
            for (k in 0 until cols) r.addView(if (i + k < n) make(i + k) else View(a), lin(0, WRAP, 1f))
            col.addView(r, lin(MATCH, WRAP).apply { setMargins(px(side), 0, px(side), if (i + cols < n) px(gap / 2) else 0) })
        }
    }

    private fun card(i: ShelfItem, big: Boolean) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(6f), px(6f), px(6f), px(6f))
        background = pressable(null, a.pxf(12f))
        val mid = if (i.group.startsWith("p")) Gravity.CENTER_HORIZONTAL else Gravity.START
        addView(cover(i), lin(MATCH, WRAP))
        addView(one(tv(if (big) 14f else 12.5f, ui.ink, bold = true)).apply { text = i.title; gravity = mid }, lin(MATCH, WRAP).apply { topMargin = px(7f) })
        addView(one(tv(if (big) 12f else 11.5f, ui.mute)).apply { text = i.sub; gravity = mid }, lin(MATCH, WRAP))
    }

    private fun row(i: ShelfItem) = Line().also { it.show(i) }.root

    /** 一覧の1行 */
    private inner class Line {
        val root = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12f), px(6f), px(12f), px(6f))
            background = pressable(null, a.pxf(12f))
        }
        private val pic = FrameLayout(a)
        private val title = one(tv(15f, ui.ink, bold = true))
        private val sub = one(tv(12f, ui.mute))

        init {
            root.addView(pic, lin(px(48f), px(48f)))
            val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            t.addView(title)
            t.addView(sub)
            root.addView(t, lin(0, WRAP, 1f).apply { marginStart = px(12f) })
            root.tag = this
        }

        fun show(i: ShelfItem) {
            pic.removeAllViews()
            pic.addView(cover(i), FrameLayout.LayoutParams(MATCH, MATCH))
            title.text = i.title
            sub.text = i.sub
            title.setTextColor(if (i.group.isEmpty() && i.songs[0].id.toString() == host.playingId) ui.accent else ui.ink)
        }
    }

    // ───────── すべて見る・アルバムやアーティストの中

    private fun bar(title: String) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(6f), px(10f), px(20f), px(4f))
        addView(icon(Icon.BACK, ui.ink, "戻る") { goBack() })
        addView(one(tv(20f, ui.ink, bold = true)).apply { text = title }, lin(0, WRAP, 1f).apply { marginStart = px(4f) })
    }

    private fun listOf(s: Shelf, all: List<ShelfItem>, top: View?): ListView = ListView(a).apply {
        divider = null
        setSelector(android.R.color.transparent)
        clipToPadding = false
        setPadding(px(8f), 0, px(8f), px(if (land) 56f else 8f))
        if (top != null) addHeaderView(top, null, false)
        val ad = object : BaseAdapter() {
            override fun getCount() = all.size
            override fun getItem(position: Int) = all[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val l = (convertView?.tag as? Line) ?: Line()
                l.show(all[position])
                wire(l.root, s, all, position)
                return l.root
            }
        }
        adapter = ad
        this@HomePage.adapter = ad
    }

    private fun shelf(kind: String) = HomeShelf.load(a).first { it.kind == kind }

    private fun buildMore(kind: String): View {
        val s = shelf(kind)
        val all = items(s).filter { it.list != null || it.songs.isNotEmpty() }
        return LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar(HomeShelf.name(kind)))
            addView(listOf(s, all, null), lin(MATCH, 0, 1f))
        }
    }

    private fun buildGroup(kind: String, id: String): View {
        val g = items(shelf(kind)).firstOrNull { it.group == id }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(bar(g?.title ?: HomeShelf.name(kind)))
        if (g == null) {
            col.addView(note("曲が見つかりません。"))
            return col
        }
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(12f), px(8f), px(12f), px(14f)) }
        top.addView(cover(g), lin(px(if (land) 104f else 128f), WRAP))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        t.addView(tv(14f, ui.mute).apply {
            text = (if (kind == "albums") g.sub + "\n" else "") + "${g.songs.size}曲・${minutesText(g.songs.sumOf { it.durationMs })}"
            setLineSpacing(0f, 1.3f)
        })
        val btns = LinearLayout(a)
        btns.addView(pill("再生", true) { host.homePlay(g.songs, 0, g.title) }, lin(0, WRAP, 1f))
        btns.addView(pill("シャッフル", false) { host.homePlay(g.songs.shuffled(), 0, g.title) }, lin(0, WRAP, 1f).apply { marginStart = px(8f) })
        t.addView(btns, lin(MATCH, WRAP).apply { topMargin = px(12f) })
        top.addView(t, lin(0, WRAP, 1f).apply { marginStart = px(16f) })
        val one = g.songs.map { ShelfItem(it.title, it.artist.ifEmpty { "アーティスト不明" } + "・" + fmtMs(it.durationMs), listOf(it)) }
        val lv = listOf(Shelf(kind, true, HomeShelf.ROWS, 0), one, top)
        // ここから流したときは、棚の名前ではなく、アルバムやアーティストの名前で出す
        groupName = g.title
        col.addView(lv, lin(MATCH, 0, 1f))
        return col
    }

    // ───────── 編集

    private fun buildEdit(): View {
        val all = HomeShelf.load(a)
        fun done() { HomeShelf.save(a, all); host.homeShow() }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(if (land) 60f else 20f)) }
        col.addView(bar("ホームの編集"))
        col.addView(note("左の丸で出す・隠す、右の矢印で順番。名前をタップすると、見せ方を変えられます。"))
        all.forEachIndexed { i, s ->
            val name = HomeShelf.name(s.kind)
            val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = roundRect(ui.surface, a.pxf(16f)) }
            val r = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(6f), px(6f), px(4f), px(6f)) }
            r.addView(FrameLayout(a).apply {
                contentDescription = name + if (s.on) "を隠す" else "を出す"
                setOnClickListener { s.on = !s.on; done() }
                addView(ImageView(a).apply {
                    setPadding(px(5f), px(5f), px(5f), px(5f))
                    if (s.on) { background = oval(ui.accent); setImageDrawable(IconDrawable(Icon.CHECK, ui.onAccent)) }
                    else background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(px(2f), ui.mute) }
                }, FrameLayout.LayoutParams(px(26f), px(26f), Gravity.CENTER))
            }, lin(px(44f), px(44f)))
            val t = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                background = pressable(null, a.pxf(12f))
                setPadding(px(6f), 0, px(6f), 0)
                contentDescription = "${name}の見せ方を変える"
                setOnClickListener { opened = if (opened == s.kind) "" else s.kind; host.homeShow() }
            }
            t.addView(one(tv(15f, if (s.on) ui.ink else ui.mute, bold = true)).apply { text = name })
            t.addView(one(tv(12f, ui.mute)).apply {
                text = "${HomeShelf.LOOKS[s.look]}・${s.count}件" + if (HomeShelf.grouped(s.kind)) "・${HomeShelf.SORTS[s.sort]}" else ""
            })
            r.addView(t, lin(0, px(48f), 1f))
            fun move(to: Int) { all.removeAt(i); all.add(to, s); done() }
            r.addView(icon(Icon.UP, ui.ink, "${name}を上へ") { move(i - 1) }.apply { if (i == 0) visibility = View.INVISIBLE })
            r.addView(icon(Icon.DOWN, ui.ink, "${name}を下へ") { move(i + 1) }.apply { if (i == all.size - 1) visibility = View.INVISIBLE })
            box.addView(r)
            if (opened == s.kind) {
                fun pick(label: String, names: List<String>, cur: Int, set: (Int) -> Unit) {
                    box.addView(tv(12f, ui.mute).apply { text = label; setPadding(px(16f), px(4f), px(16f), px(4f)) })
                    val line = LinearLayout(a).apply { setPadding(px(12f), 0, px(12f), px(8f)) }
                    names.forEachIndexed { k, n ->
                        line.addView(pill(n, k == cur) { set(k); done() }.apply {
                            contentDescription = "$label：$n" + if (k == cur) "（使用中）" else ""
                        }, lin(0, WRAP, n.length.toFloat().coerceAtLeast(3f)).apply { if (k > 0) marginStart = px(5f) })
                    }
                    box.addView(line)
                }
                pick("見せ方", HomeShelf.LOOKS, s.look) { s.look = it }
                pick("ホームに出す数", HomeShelf.COUNTS.map { "${it}件" }, HomeShelf.COUNTS.indexOf(s.count)) { s.count = HomeShelf.COUNTS[it] }
                if (HomeShelf.grouped(s.kind)) pick("並び順", HomeShelf.SORTS, s.sort) { s.sort = it }
            }
            col.addView(box, lin(MATCH, WRAP).apply { setMargins(px(14f), 0, px(14f), px(8f)) })
        }
        if (!ui.jacket) {
            val blur = Prefs.homeBlur(a)
            col.addView(pill("背景に、いまの曲のジャケットをぼかして敷く：" + if (blur) "オン" else "オフ", false) {
                Prefs.setHomeBlur(a, !blur)
                host.homeShow()
            }, lin(MATCH, WRAP).apply { setMargins(px(14f), px(8f), px(14f), px(8f)) })
        }
        col.addView(pill("棚をはじめの並びに戻す", false) { opened = ""; HomeShelf.reset(a); host.homeShow() },
            lin(MATCH, WRAP).apply { setMargins(px(14f), 0, px(14f), px(8f)) })
        col.addView(note("聴いた記録は、この端末の中だけに残ります。"))
        return scroll(col)
    }

    /** 作り直しても、見ていた高さのままにする */
    private fun scroll(v: View): ScrollView {
        val key = here
        return ScrollView(a).apply {
            addView(v)
            val y = scrolls[key] ?: 0
            if (y > 0) viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    viewTreeObserver.removeOnGlobalLayoutListener(this)
                    scrollTo(0, y)
                }
            })
            setOnScrollChangeListener { _, _, top, _, _ -> scrolls[key] = top }
        }
    }
}
