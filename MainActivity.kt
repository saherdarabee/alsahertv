package com.alsaher.tv.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.leanback.widget.VerticalGridView
import androidx.lifecycle.lifecycleScope
import com.alsaher.tv.R
import com.alsaher.tv.data.Kind
import com.alsaher.tv.data.Library
import com.alsaher.tv.data.LibraryStore
import com.alsaher.tv.data.Prefs
import com.alsaher.tv.data.Repository
import com.alsaher.tv.data.Section
import com.alsaher.tv.ui.theme.Palette
import com.alsaher.tv.ui.theme.ThemeManager
import com.alsaher.tv.ui.theme.Ui
import com.alsaher.tv.update.AppUpdater
import kotlinx.coroutines.launch

enum class Tab { CHANNELS, SERIES, MOVIES }

/** يبني محتوى كل قسم من المكتبة. */
object PageBuilder {
    fun build(activity: FragmentActivity, lib: Library, tab: Tab): List<PageItem> {
        val (sections, kind) = when (tab) {
            Tab.CHANNELS -> lib.channels to Kind.CHANNEL
            Tab.SERIES -> lib.series to Kind.SERIES
            Tab.MOVIES -> lib.movies to Kind.MOVIE
        }
        val total = sections.flatMap { it.items }.distinctBy { it.id }.size
        val label = when (tab) {
            Tab.CHANNELS -> activity.getString(R.string.page_channels, total)
            Tab.SERIES -> activity.getString(R.string.page_series, total)
            Tab.MOVIES -> activity.getString(R.string.page_movies, total)
        }
        val out = ArrayList<PageItem>()
        out.add(PageItem.Hero(label))

        val favorites = Prefs.favorites(activity)
            .mapNotNull { LibraryStore.find(it) }
            .filter { it.kind == kind }
        if (favorites.isNotEmpty()) {
            out.add(PageItem.Row("${tab.name}:fav", activity.getString(R.string.row_favorites), favorites))
        }
        sections.forEachIndexed { i, s: Section ->
            if (s.items.isNotEmpty()) out.add(PageItem.Row("${tab.name}:$i:${s.title}", s.title, s.items))
        }
        if (sections.isEmpty()) out.add(PageItem.Message(activity.getString(R.string.empty_page)))
        return out
    }
}

/** الشاشة الرئيسية: شريط علوي فيه 3 أقسام (القنوات، المسلسلات، الأفلام) + بحث + إعدادات. */
class MainActivity : FragmentActivity() {

    private lateinit var palette: Palette
    private var themeSignature = ""
    private lateinit var grid: VerticalGridView
    private lateinit var progress: ProgressBar
    private lateinit var tabs: Map<Tab, TextView>
    private lateinit var adapter: PageAdapter

    private var currentTab = Tab.CHANNELS
    private var renderedSignature: String? = null
    private var renderedFavorites: Set<String> = emptySet()
    private val handler = Handler(Looper.getMainLooper())
    private var pendingTab: Tab? = null
    private val switchTabRunnable = Runnable { pendingTab?.let { selectTab(it, fromFocus = true) } }
    private var lastBackPress = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        palette = ThemeManager.current(this)
        themeSignature = ThemeManager.signature(this)
        currentTab = savedInstanceState?.getString(KEY_TAB)?.let { name ->
            Tab.values().firstOrNull { it.name == name }
        } ?: Tab.CHANNELS

        grid = findViewById(R.id.page_grid)
        progress = findViewById(R.id.top_progress)
        tabs = mapOf(
            Tab.CHANNELS to findViewById(R.id.tab_channels),
            Tab.SERIES to findViewById(R.id.tab_series),
            Tab.MOVIES to findViewById(R.id.tab_movies)
        )
        applyTheme()

        adapter = PageAdapter(palette, ThemeManager.cardScale(this)) { item, siblings ->
            Navigator.open(this, item, siblings)
        }
        grid.adapter = adapter

        for ((tab, view) in tabs) {
            view.nextFocusDownId = R.id.page_grid
            view.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && tab != currentTab) {
                    pendingTab = tab
                    handler.removeCallbacks(switchTabRunnable)
                    handler.postDelayed(switchTabRunnable, 250)
                }
            }
            view.setOnClickListener {
                selectTab(tab, fromFocus = false)
                grid.requestFocus()
            }
        }
        findViewById<View>(R.id.btn_search).apply {
            nextFocusDownId = R.id.page_grid
            setOnClickListener { startActivity(Intent(this@MainActivity, SearchActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_settings).apply {
            nextFocusDownId = R.id.page_grid
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }

        updateTabStates()
        tabs[currentTab]?.requestFocus()
        loadLibrary()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TAB, currentTab.name)
    }

    override fun onResume() {
        super.onResume()
        // إذا تغيّر الثيم أو حجم البطاقات من الإعدادات نعيد بناء الشاشة
        if (ThemeManager.signature(this) != themeSignature) {
            recreate()
            return
        }
        val lib = LibraryStore.library ?: return
        if (lib.signature() != renderedSignature || Prefs.favorites(this) != renderedFavorites) {
            render(lib, keepSelection = true)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun applyTheme() {
        val p = palette
        findViewById<View>(R.id.home_root).setBackgroundColor(p.bg)
        findViewById<View>(R.id.top_bar).background = Ui.gradient(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(p.bg, p.bg, Ui.withAlpha(p.bg, 0))
        )
        val radius = Ui.dp(this, 24f).toFloat()
        for (tv in tabs.values) {
            tv.background = Ui.states(
                normal = Ui.rounded(0x00000000, radius),
                focused = Ui.rounded(p.accent, radius),
                selected = Ui.rounded(Ui.withAlpha(p.accent, 40), radius, p.accent, Ui.dp(this, 2f))
            )
            tv.setTextColor(Ui.textStates(p.textDim, p.onAccent, p.accent))
        }
        for (id in intArrayOf(R.id.btn_search, R.id.btn_settings)) {
            val iv = findViewById<ImageView>(id)
            iv.background = Ui.states(
                Ui.rounded(Ui.withAlpha(p.text, 25), Ui.dp(this, 25f).toFloat()),
                Ui.rounded(p.accent, Ui.dp(this, 25f).toFloat())
            )
            iv.imageTintList = Ui.textStates(p.text, p.onAccent)
        }
    }

    private fun updateTabStates() {
        for ((tab, view) in tabs) view.isSelected = tab == currentTab
    }

    private fun selectTab(tab: Tab, fromFocus: Boolean) {
        if (tab == currentTab && fromFocus) return
        currentTab = tab
        updateTabStates()
        LibraryStore.library?.let { render(it, keepSelection = false) }
        grid.setSelectedPosition(0)
    }

    private fun render(lib: Library, keepSelection: Boolean) {
        renderedSignature = lib.signature()
        renderedFavorites = Prefs.favorites(this)
        adapter.submit(PageBuilder.build(this, lib, currentTab), keepSelection)
    }

    private fun loadLibrary() {
        val appCtx = applicationContext
        lifecycleScope.launch {
            val offline = try {
                Repository.load(appCtx, online = false)
            } catch (e: Exception) {
                Library.EMPTY
            }
            LibraryStore.set(offline)
            render(offline, keepSelection = false)

            progress.visibility = View.VISIBLE
            val online = try {
                Repository.load(appCtx, online = true)
            } catch (e: Exception) {
                null
            }
            progress.visibility = View.GONE

            if (online != null && !online.isEmpty()) {
                LibraryStore.set(online)
                if (online.signature() != renderedSignature) render(online, keepSelection = true)
            } else if (offline.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.content_update_failed, Toast.LENGTH_LONG).show()
            }
            AppUpdater.check(this@MainActivity, manual = false)
        }
    }

    /** رقم أول صف بطاقات في الصفحة (بعد البانر). */
    private fun firstRowPosition(): Int {
        val idx = adapter.items.indexOfFirst { it is PageItem.Row }
        return if (idx < 0) 0 else idx
    }

    private fun isInTopBar(focused: View?): Boolean {
        if (focused == null) return false
        return tabs.values.any { it == focused } || focused.id == R.id.btn_search || focused.id == R.id.btn_settings
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // سهم للأعلى من أول صف: انتقل للشريط العلوي
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN) {
            val focused = currentFocus
            if (!isInTopBar(focused) && grid.getSelectedPosition() <= firstRowPosition()) {
                tabs[currentTab]?.requestFocus()
                return true
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            val inTopBar = isInTopBar(currentFocus)
            if (!inTopBar) {
                // من المحتوى: ارجع للشريط العلوي
                grid.setSelectedPosition(0)
                tabs[currentTab]?.requestFocus()
                return true
            }
            val now = System.currentTimeMillis()
            if (now - lastBackPress > 2500) {
                lastBackPress = now
                Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show()
                return true
            }
            finish()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val KEY_TAB = "tab"
    }
}
