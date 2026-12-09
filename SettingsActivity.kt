package com.alsaher.tv.ui

import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.alsaher.tv.BuildConfig
import com.alsaher.tv.R
import com.alsaher.tv.data.LibraryStore
import com.alsaher.tv.data.Repository
import com.alsaher.tv.ui.theme.Palette
import com.alsaher.tv.ui.theme.ThemeManager
import com.alsaher.tv.ui.theme.Ui
import com.alsaher.tv.update.AppUpdater
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** الإعدادات: الثيمات والألوان، حجم البطاقات، تحديث المحتوى، وتحديث التطبيق. */
class SettingsActivity : FragmentActivity() {

    private lateinit var p: Palette
    private lateinit var container: LinearLayout
    private var busy = false
    private var focusPaletteId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        focusPaletteId = savedInstanceState?.getString(KEY_FOCUS) ?: intent.getStringExtra(KEY_FOCUS)
        build()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        focusPaletteId?.let { outState.putString(KEY_FOCUS, it) }
    }

    private fun build() {
        p = ThemeManager.current(this)
        findViewById<View>(R.id.settings_root).setBackgroundColor(p.bg)
        container = findViewById(R.id.settings_container)
        container.removeAllViews()

        container.addView(text(getString(R.string.settings_title), 34f, p.text, bold = true))

        // ---------- المظهر ----------
        section(getString(R.string.settings_appearance))
        container.addView(text(getString(R.string.settings_appearance_hint), 16f, p.textDim))
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14f), 0, dp(14f))
            clipChildren = false
            clipToPadding = false
        }
        var focusTarget: View? = null
        for (palette in ThemeManager.palettes) {
            val sw = swatch(palette, palette.id == p.id)
            swatchRow.addView(sw)
            if (palette.id == (focusPaletteId ?: p.id)) focusTarget = sw
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(swatchRow)
        }
        container.addView(scroller)

        // ---------- حجم البطاقات ----------
        section(getString(R.string.settings_card_size))
        val sizeRow = row()
        val currentScale = ThemeManager.cardScale(this)
        for ((scale, label) in ThemeManager.cardScales) {
            sizeRow.addView(pill(label, selected = scale == currentScale) {
                ThemeManager.setCardScale(this, scale)
                build()
            })
        }
        container.addView(sizeRow)

        // ---------- المحتوى ----------
        section(getString(R.string.settings_content))
        val contentRow = row()
        contentRow.addView(pill(getString(R.string.action_refresh)) { refreshContent(clear = false) })
        contentRow.addView(pill(getString(R.string.action_clear_cache)) { refreshContent(clear = true) })
        container.addView(contentRow)

        // ---------- التطبيق ----------
        section(getString(R.string.settings_app))
        val appRow = row()
        appRow.addView(pill(getString(R.string.action_update)) { AppUpdater.check(this, manual = true) })
        appRow.addView(pill(getString(R.string.action_about)) {
            AlertDialog.Builder(this)
                .setTitle(R.string.about_title)
                .setMessage(getString(R.string.about_message, BuildConfig.VERSION_NAME))
                .setPositiveButton(R.string.ok, null)
                .show()
        })
        container.addView(appRow)
        container.addView(text(getString(R.string.version_label, BuildConfig.VERSION_NAME), 14f, p.textDim).apply {
            setPadding(0, dp(28f), 0, 0)
        })

        (focusTarget ?: swatchRow.getChildAt(0))?.requestFocus()
    }

    private fun refreshContent(clear: Boolean) {
        if (busy) return
        busy = true
        if (clear) Toast.makeText(this, R.string.cache_cleared, Toast.LENGTH_SHORT).show()
        val appCtx = applicationContext
        lifecycleScope.launch {
            val lib = try {
                if (clear) {
                    Repository.clearCache(appCtx)
                    Glide.get(appCtx).clearMemory()
                    withContext(Dispatchers.IO) { Glide.get(appCtx).clearDiskCache() }
                }
                Repository.load(appCtx, online = true)
            } catch (e: Exception) {
                null
            }
            busy = false
            if (lib != null && !lib.isEmpty()) {
                LibraryStore.set(lib)
                Toast.makeText(this@SettingsActivity, R.string.content_updated, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this@SettingsActivity, R.string.content_update_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---------------- أدوات بناء الواجهة ----------------

    private fun dp(v: Float) = Ui.dp(this, v)

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }

    private fun section(title: String) {
        val t = text(title, 22f, p.accent, bold = true)
        t.setPadding(0, dp(30f), 0, dp(8f))
        container.addView(t)
    }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(8f), 0, dp(8f))
    }

    private fun pill(label: String, selected: Boolean = false, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = if (selected) "✓  $label" else label
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(28f), dp(12f), dp(28f), dp(12f))
            background = Ui.pillButton(this@SettingsActivity, p, selected)
            setTextColor(Ui.pillText(p))
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.marginEnd = dp(16f) }
            setOnClickListener { onClick() }
        }

    /** مربع معاينة لثيم: يعرض ألوانه واسمه. */
    private fun swatch(palette: Palette, selected: Boolean): View {
        val radius = dp(14f).toFloat()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            isFocusable = true
            isFocusableInTouchMode = true
            val normal = Ui.rounded(
                0x00000000, radius,
                if (selected) p.accent else Ui.withAlpha(p.text, 40),
                if (selected) dp(3f) else dp(1f)
            )
            val focused = Ui.rounded(Ui.withAlpha(p.accent, 60), radius, p.accent, dp(3f))
            background = Ui.states(normal, focused)
            layoutParams = LinearLayout.LayoutParams(dp(138f), ViewGroup.LayoutParams.WRAP_CONTENT)
                .also { it.marginEnd = dp(14f) }
        }
        val preview = FrameLayout(this).apply {
            background = Ui.gradient(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(palette.bg, palette.surface, palette.accent2),
                dp(10f).toFloat()
            )
        }
        val dot = View(this).apply {
            background = Ui.rounded(palette.accent, dp(12f).toFloat())
        }
        preview.addView(dot, FrameLayout.LayoutParams(dp(56f), dp(24f), Gravity.CENTER))
        box.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(70f)))
        val label = text((if (selected) "✓ " else "") + palette.name, 15f, p.text, bold = selected).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(0, dp(8f), 0, 0)
        }
        box.addView(label)
        box.setOnFocusChangeListener { v, hasFocus ->
            val s = if (hasFocus) 1.06f else 1f
            v.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }
        box.setOnClickListener {
            ThemeManager.setPalette(this, palette.id)
            focusPaletteId = palette.id
            build()
        }
        return box
    }

    companion object {
        private const val KEY_FOCUS = "focus_palette"
    }
}
