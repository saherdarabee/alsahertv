package com.alsaher.tv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.leanback.widget.HorizontalGridView
import androidx.recyclerview.widget.RecyclerView
import com.alsaher.tv.R
import com.alsaher.tv.data.Kind
import com.alsaher.tv.data.MediaItem
import com.alsaher.tv.ui.theme.Palette
import com.alsaher.tv.ui.theme.Ui
import com.bumptech.glide.Glide

/** عناصر صفحة القسم: بانر علوي، صفوف بطاقات، أو رسالة. */
sealed class PageItem {
    data class Hero(val pageLabel: String) : PageItem()
    data class Row(val key: String, val title: String, val items: List<MediaItem>) : PageItem()
    data class Message(val text: String) : PageItem()
}

typealias OnCardClick = (item: MediaItem, siblings: List<MediaItem>) -> Unit

/** محوّل الصفحة الرئيسية (عمودي): كل عنصر فيه بانر أو صف أو رسالة. */
class PageAdapter(
    private val palette: Palette,
    private val cardScale: Float,
    private val onClick: OnCardClick
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var items: List<PageItem> = emptyList()
        private set

    /** آخر بطاقة كانت محددة في كل صف، حتى يرجع المستخدم لنفس المكان. */
    private val rowSelection = HashMap<String, Int>()

    fun submit(newItems: List<PageItem>, keepSelection: Boolean) {
        if (!keepSelection) rowSelection.clear()
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is PageItem.Hero -> TYPE_HERO
        is PageItem.Row -> TYPE_ROW
        is PageItem.Message -> TYPE_MESSAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HERO -> HeroHolder(inflater.inflate(R.layout.item_hero, parent, false), palette)
            TYPE_ROW -> RowHolder(inflater.inflate(R.layout.item_row, parent, false), palette)
            else -> MessageHolder(inflater.inflate(R.layout.item_message, parent, false) as TextView, palette)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is PageItem.Hero -> (holder as HeroHolder).bind(item)
            is PageItem.Row -> (holder as RowHolder).bind(item)
            is PageItem.Message -> (holder as MessageHolder).text.text = item.text
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is RowHolder) holder.saveSelection()
        super.onViewRecycled(holder)
    }

    class HeroHolder(view: View, p: Palette) : RecyclerView.ViewHolder(view) {
        private val pageLabel: TextView = view.findViewById(R.id.hero_page)

        init {
            val ctx = view.context
            val box: View = view.findViewById(R.id.hero_box)
            box.background = Ui.gradient(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(p.surface, Ui.withAlpha(p.accent2, 200), p.surface),
                Ui.dp(ctx, 18f).toFloat()
            )
            view.findViewById<TextView>(R.id.hero_title).setTextColor(p.text)
            view.findViewById<TextView>(R.id.hero_subtitle).setTextColor(p.textDim)
            view.findViewById<TextView>(R.id.hero_features).setTextColor(p.accent)
            pageLabel.setTextColor(p.onAccent)
            pageLabel.background = Ui.rounded(p.accent, Ui.dp(ctx, 20f).toFloat())
        }

        fun bind(item: PageItem.Hero) {
            pageLabel.text = item.pageLabel
        }
    }

    class MessageHolder(val text: TextView, p: Palette) : RecyclerView.ViewHolder(text) {
        init {
            text.setTextColor(p.textDim)
        }
    }

    inner class RowHolder(view: View, private val p: Palette) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.row_title)
        private val grid: HorizontalGridView = view.findViewById(R.id.row_grid)
        private var key: String? = null

        init {
            title.setTextColor(p.text)
            grid.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT)
            grid.setNumRows(1)
            grid.setHasFixedSize(false)
        }

        fun bind(row: PageItem.Row) {
            key = row.key
            title.text = row.title
            grid.adapter = CardAdapter(row.items, p, cardScale, onClick)
            val saved = rowSelection[row.key] ?: 0
            if (saved in row.items.indices) grid.setSelectedPosition(saved)
        }

        fun saveSelection() {
            val k = key ?: return
            rowSelection[k] = grid.getSelectedPosition()
        }
    }

    companion object {
        private const val TYPE_HERO = 0
        private const val TYPE_ROW = 1
        private const val TYPE_MESSAGE = 2
    }
}

/** بطاقات صف واحد (أفقي). */
class CardAdapter(
    private val items: List<MediaItem>,
    private val p: Palette,
    private val scale: Float,
    private val onClick: OnCardClick
) : RecyclerView.Adapter<CardAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val root: LinearLayout = view as LinearLayout
        val frame: FrameLayout = view.findViewById(R.id.card_frame)
        val image: ImageView = view.findViewById(R.id.card_image)
        val badge: TextView = view.findViewById(R.id.card_badge)
        val title: TextView = view.findViewById(R.id.card_title)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_card, parent, false)
        val h = Holder(view)
        val ctx = parent.context
        val radius = Ui.dp(ctx, 12f).toFloat()
        val stroke = Ui.dp(ctx, 3f)
        val normalBg = Ui.rounded(p.card, radius)
        val focusBg = Ui.rounded(p.card, radius, p.accent, stroke)
        h.frame.background = normalBg
        h.frame.clipToOutline = true
        h.title.setTextColor(p.textDim)
        h.root.setOnFocusChangeListener { v, hasFocus ->
            h.frame.background = if (hasFocus) focusBg else normalBg
            h.title.setTextColor(if (hasFocus) p.accent else p.textDim)
            val target = if (hasFocus) 1.1f else 1.0f
            v.animate().scaleX(target).scaleY(target).setDuration(150).start()
            v.elevation = if (hasFocus) Ui.dp(ctx, 8f).toFloat() else 0f
        }
        h.root.setOnClickListener {
            val pos = h.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION && pos < items.size) onClick(items[pos], items)
        }
        return h
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val ctx = holder.root.context
        val isChannel = item.kind == Kind.CHANNEL
        val w = Ui.dp(ctx, (if (isChannel) 196f else 140f) * scale)
        val h = Ui.dp(ctx, (if (isChannel) 112f else 210f) * scale)

        holder.frame.layoutParams = holder.frame.layoutParams.also {
            it.width = w
            it.height = h
        }
        holder.title.layoutParams = holder.title.layoutParams.also { it.width = w }
        holder.title.text = item.title

        val badgeText = when (item.kind) {
            Kind.CHANNEL -> ctx.getString(R.string.badge_live)
            else -> item.year
        }
        if (badgeText.isNullOrBlank()) {
            holder.badge.visibility = View.GONE
        } else {
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = badgeText
            holder.badge.background = Ui.rounded(
                if (isChannel) p.live else Ui.withAlpha(0xFF000000.toInt(), 170),
                Ui.dp(ctx, 6f).toFloat()
            )
        }

        val pad = if (isChannel) Ui.dp(ctx, 14f) else 0
        holder.image.setPadding(pad, pad, pad, pad)
        holder.image.scaleType = if (isChannel) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        val fallback = if (isChannel) R.drawable.ic_tv else R.drawable.ic_movie

        val glide = Glide.with(ctx.applicationContext)
        glide.clear(holder.image)
        if (item.poster.isNullOrBlank()) {
            holder.image.setImageResource(fallback)
            holder.image.setColorFilter(Ui.withAlpha(p.textDim, 120))
        } else {
            holder.image.clearColorFilter()
            val req = glide.load(item.poster).error(fallback)
            if (isChannel) req.fitCenter().into(holder.image) else req.centerCrop().into(holder.image)
        }
    }

    override fun onViewRecycled(holder: Holder) {
        Glide.with(holder.root.context.applicationContext).clear(holder.image)
        holder.root.scaleX = 1f
        holder.root.scaleY = 1f
        super.onViewRecycled(holder)
    }
}
