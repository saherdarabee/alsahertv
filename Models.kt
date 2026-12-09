package com.alsaher.tv.data

enum class Kind { MOVIE, SERIES, CHANNEL, ACTION }

/** حلقة (أو جزء من فيلم) قابلة للتشغيل مباشرة. */
data class Episode(
    val title: String,
    val url: String,
    val season: Int = 1,
    val headers: Map<String, String> = emptyMap()
)

/** أي عنصر يظهر في المكتبة: فيلم، مسلسل، قناة، أو زر إعدادات. */
data class MediaItem(
    val id: String,
    val kind: Kind,
    val title: String,
    val description: String = "",
    val poster: String? = null,
    val backdrop: String? = null,
    val year: String? = null,
    /** رابط تشغيل مباشر (للقنوات والأفلام اليدوية). */
    val streamUrl: String? = null,
    /** معرّف عنصر في Internet Archive يتم جلب ملفاته عند الفتح. */
    val archiveId: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** حلقات المسلسلات المضافة يدوياً في الكتالوج. */
    val episodes: List<Episode> = emptyList(),
    val group: String = "",
    val iconRes: Int = 0
)

data class Section(val title: String, val items: List<MediaItem>)

data class Library(
    val channels: List<Section>,
    val movies: List<Section>,
    val series: List<Section>
) {
    fun allItems(): List<MediaItem> = (channels + movies + series).flatMap { it.items }

    fun isEmpty(): Boolean = channels.isEmpty() && movies.isEmpty() && series.isEmpty()

    /** بصمة بسيطة لمعرفة إن تغيّر المحتوى، لتجنب إعادة رسم الشاشة بلا داعٍ. */
    fun signature(): String = buildString {
        for (s in channels + movies + series) {
            append(s.title).append(':').append(s.items.size).append(':')
            append(s.items.firstOrNull()?.id ?: "").append('|')
        }
    }

    companion object {
        val EMPTY = Library(emptyList(), emptyList(), emptyList())
    }
}

/** عنصر في قائمة التشغيل الحالية للمشغّل. */
data class Playable(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

object PlayerQueue {
    @Volatile var items: List<Playable> = emptyList()
    @Volatile var index: Int = 0
    @Volatile var live: Boolean = false

    fun set(items: List<Playable>, index: Int, live: Boolean) {
        this.items = items
        this.index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        this.live = live
    }

    val current: Playable? get() = items.getOrNull(index)
}
