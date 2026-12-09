package com.alsaher.tv.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.leanback.widget.VerticalGridView
import androidx.lifecycle.lifecycleScope
import com.alsaher.tv.R
import com.alsaher.tv.data.LibraryStore
import com.alsaher.tv.data.MediaItem
import com.alsaher.tv.ui.theme.ThemeManager
import com.alsaher.tv.ui.theme.Ui
import kotlinx.coroutines.launch

/** البحث في كل الأقسام، والنتائج مقسمة: قنوات، مسلسلات، أفلام. */
class SearchActivity : FragmentActivity() {

    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var grid: VerticalGridView
    private lateinit var adapter: PageAdapter
    private val handler = Handler(Looper.getMainLooper())
    private val searchRunnable = Runnable { runSearch() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        val p = ThemeManager.current(this)

        findViewById<android.view.View>(R.id.search_root).setBackgroundColor(p.bg)
        input = findViewById(R.id.search_input)
        status = findViewById(R.id.search_status)
        grid = findViewById(R.id.search_grid)

        val r = Ui.dp(this, 32f).toFloat()
        input.background = Ui.states(
            Ui.rounded(p.surface, r, Ui.withAlpha(p.text, 50), Ui.dp(this, 1f)),
            Ui.rounded(p.surface, r, p.accent, Ui.dp(this, 2f))
        )
        input.setTextColor(p.text)
        input.setHintTextColor(p.textDim)
        status.setTextColor(p.textDim)

        adapter = PageAdapter(p, ThemeManager.cardScale(this)) { item, siblings ->
            Navigator.open(this, item, siblings)
        }
        grid.adapter = adapter

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                handler.removeCallbacks(searchRunnable)
                handler.postDelayed(searchRunnable, 400)
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                runSearch()
                hideKeyboard()
                if (adapter.itemCount > 0) grid.requestFocus()
                true
            } else {
                false
            }
        }

        val appCtx = applicationContext
        lifecycleScope.launch { LibraryStore.ensure(appCtx) }
        input.requestFocus()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP &&
            event.action == android.view.KeyEvent.ACTION_DOWN &&
            currentFocus != input && grid.getSelectedPosition() <= 0
        ) {
            input.requestFocus()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun runSearch() {
        val term = input.text?.toString()?.trim().orEmpty()
        if (term.length < 2) {
            status.text = getString(R.string.search_type_more)
            adapter.submit(emptyList(), keepSelection = false)
            return
        }
        val lib = LibraryStore.library ?: return
        val rows = ArrayList<PageItem>()
        var total = 0
        fun add(title: String, items: List<MediaItem>) {
            val matches = items.asSequence()
                .filter { it.title.contains(term, ignoreCase = true) }
                .distinctBy { it.id }
                .take(80)
                .toList()
            if (matches.isNotEmpty()) {
                total += matches.size
                rows.add(PageItem.Row("search:$title", "$title  (${matches.size})", matches))
            }
        }
        add(getString(R.string.tab_channels), lib.channels.flatMap { it.items })
        add(getString(R.string.tab_series), lib.series.flatMap { it.items })
        add(getString(R.string.tab_movies), lib.movies.flatMap { it.items })
        status.text = if (total == 0) getString(R.string.search_no_results) else getString(R.string.search_results, total)
        adapter.submit(rows, keepSelection = false)
    }
}
