package com.alsaher.tv.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** ذاكرة محلية لكل مصدر تم تنزيله، حتى يعمل التطبيق فوراً وبدون إنترنت. */
class SourceCache(context: Context) {
    private val dir = File(context.filesDir, "sources").apply { mkdirs() }

    private fun fileFor(url: String) =
        File(dir, "src_" + Integer.toHexString(url.hashCode()) + "_" + url.length + ".txt")

    fun read(url: String): String? = try {
        fileFor(url).takeIf { it.exists() && it.length() > 0 }?.readText()
    } catch (e: Exception) {
        null
    }

    fun write(url: String, text: String) {
        try {
            val f = fileFor(url)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        } catch (e: Exception) {
            Log.w(TAG, "cache write failed", e)
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    companion object { private const val TAG = "SourceCache" }
}

/** المكتبة الحالية في الذاكرة. */
object LibraryStore {
    @Volatile var library: Library? = null
        private set
    @Volatile private var index: Map<String, MediaItem> = emptyMap()

    fun set(lib: Library) {
        index = lib.allItems().associateBy { it.id }
        library = lib
    }

    fun find(id: String): MediaItem? = index[id]

    suspend fun ensure(context: Context): Library {
        library?.let { return it }
        val lib = Repository.load(context.applicationContext, online = false)
        set(lib)
        return lib
    }
}

/**
 * يبني مكتبة التطبيق من:
 *  1) الكتالوج catalog.json (من GitHub، أو النسخة المحفوظة، أو المضمّنة في التطبيق)
 *  2) قوائم القنوات M3U المذكورة في الكتالوج
 *  3) استعلامات Internet Archive التلقائية للأفلام والمسلسلات
 */
object Repository {
    private const val TAG = "Repository"
    private const val ASSET_CATALOG = "catalog.json"
    private val mutex = Mutex()

    suspend fun load(context: Context, online: Boolean): Library = withContext(Dispatchers.IO) {
        mutex.withLock { build(context.applicationContext, online) }
    }

    private suspend fun build(ctx: Context, online: Boolean): Library = coroutineScope {
        val cache = SourceCache(ctx)
        val bundled = readAsset(ctx)

        val remoteText = if (Config.isRepoConfigured) fetch(cache, Config.CATALOG_URL, online) else null
        val catalog = parseJson(remoteText) ?: parseJson(bundled) ?: JSONObject()

        // ---------- القنوات ----------
        val live = catalog.optJSONObject("live")
        val playlistJobs = objects(live?.optJSONArray("playlists")).map { p ->
            async {
                val url = p.optString("url")
                val text = fetch(cache, url, online)
                if (text == null) emptyList() else try {
                    M3uParser.parse(text)
                } catch (e: Exception) {
                    Log.w(TAG, "m3u parse failed: $url", e)
                    emptyList()
                }
            }
        }

        // ---------- الأفلام والمسلسلات من Internet Archive ----------
        val moviesObj = catalog.optJSONObject("movies")
        val seriesObj = catalog.optJSONObject("series")
        val movieArchiveJobs = objects(moviesObj?.optJSONArray("archive")).map { q ->
            async { archiveSection(cache, q, Kind.MOVIE, online) }
        }
        val seriesArchiveJobs = objects(seriesObj?.optJSONArray("archive")).map { q ->
            async { archiveSection(cache, q, Kind.SERIES, online) }
        }

        val manualChannels = objects(live?.optJSONArray("channels")).mapNotNull { o ->
            val url = o.optString("url").trim()
            if (url.isEmpty()) null else channelItem(
                name = o.optString("name").ifBlank { o.optString("title") },
                url = url,
                logo = o.optString("logo").ifBlank { null },
                group = o.optString("group"),
                headers = headersOf(o.optJSONObject("headers"))
            )
        }
        val playlistChannels = playlistJobs.awaitAll().flatten().map { e ->
            channelItem(e.name, e.url, e.logo, e.group, e.headers)
        }
        val channelSections = groupChannels(ctx, (manualChannels + playlistChannels).distinctBy { it.streamUrl })

        val movieSections = manualSections(moviesObj?.optJSONArray("sections"), Kind.MOVIE) +
            movieArchiveJobs.awaitAll().filterNotNull()
        val seriesSections = manualSections(seriesObj?.optJSONArray("sections"), Kind.SERIES) +
            seriesArchiveJobs.awaitAll().filterNotNull()

        Library(channelSections, movieSections, seriesSections)
    }

    /** يحاول التنزيل من الإنترنت، وإن فشل يرجع للنسخة المحفوظة. */
    private fun fetch(cache: SourceCache, url: String, online: Boolean): String? {
        if (url.isBlank()) return null
        if (online) {
            try {
                val text = Net.getText(url)
                if (text.isNotBlank()) {
                    cache.write(url, text)
                    return text
                }
            } catch (e: Exception) {
                Log.w(TAG, "fetch failed: $url -> ${e.message}")
            }
        }
        return cache.read(url)
    }

    private fun archiveSection(cache: SourceCache, q: JSONObject, kind: Kind, online: Boolean): Section? {
        val title = q.optString("title").ifBlank { return null }
        val query = q.optString("query").ifBlank { return null }
        val sort = q.optString("sort").ifBlank { "downloads desc" }
        val rows = q.optInt("rows", 60)
        val url = ArchiveOrg.searchUrl(query, sort, rows)
        val text = fetch(cache, url, online) ?: return null
        return try {
            val items = ArchiveOrg.parseSearch(text, kind, title)
            if (items.isEmpty()) null else Section(title, items)
        } catch (e: Exception) {
            Log.w(TAG, "archive parse failed: $title", e)
            null
        }
    }

    private fun manualSections(arr: JSONArray?, kind: Kind): List<Section> =
        objects(arr).mapNotNull { s ->
            val title = s.optString("title").ifBlank { return@mapNotNull null }
            val items = objects(s.optJSONArray("items")).mapNotNull { manualItem(it, kind, title) }
            if (items.isEmpty()) null else Section(title, items)
        }

    private fun manualItem(o: JSONObject, kind: Kind, group: String): MediaItem? {
        val title = o.optString("title").trim()
        if (title.isEmpty()) return null
        val url = o.optString("url").trim().ifBlank { null }
        val archiveId = o.optString("archiveId").trim().ifBlank { null }
        val episodes = objects(o.optJSONArray("episodes")).mapNotNull { e ->
            val eu = e.optString("url").trim()
            if (eu.isEmpty()) null else Episode(
                title = e.optString("title").ifBlank { eu.substringAfterLast('/') },
                url = eu,
                season = e.optInt("season", 1),
                headers = headersOf(e.optJSONObject("headers"))
            )
        }
        if (url == null && archiveId == null && episodes.isEmpty()) return null
        val poster = o.optString("poster").ifBlank { null } ?: archiveId?.let { ArchiveOrg.thumbnail(it) }
        val prefix = if (kind == Kind.SERIES) "s:" else "m:"
        return MediaItem(
            id = prefix + Integer.toHexString((title + (url ?: archiveId ?: "")).hashCode()),
            kind = kind,
            title = title,
            description = o.optString("description"),
            poster = poster,
            backdrop = o.optString("backdrop").ifBlank { null } ?: poster,
            year = o.optString("year").ifBlank { null },
            streamUrl = url,
            archiveId = archiveId,
            headers = headersOf(o.optJSONObject("headers")),
            episodes = episodes,
            group = group
        )
    }

    private fun channelItem(
        name: String,
        url: String,
        logo: String?,
        group: String,
        headers: Map<String, String>
    ) = MediaItem(
        id = "ch:" + Integer.toHexString(url.hashCode()) + Integer.toHexString(name.hashCode()),
        kind = Kind.CHANNEL,
        title = name.ifBlank { "قناة" },
        poster = logo,
        streamUrl = url,
        headers = headers,
        group = group
    )

    private val groupNames = mapOf(
        "news" to "أخبار", "general" to "عامة", "entertainment" to "ترفيه", "kids" to "أطفال",
        "religious" to "دينية", "sports" to "رياضة", "music" to "موسيقى", "movies" to "أفلام",
        "series" to "مسلسلات", "documentary" to "وثائقية", "culture" to "ثقافة", "education" to "تعليمية",
        "business" to "اقتصاد", "lifestyle" to "منوعات", "cooking" to "طبخ", "comedy" to "كوميديا",
        "family" to "عائلية", "legislative" to "برلمانية", "shop" to "تسوق", "weather" to "طقس",
        "animation" to "رسوم متحركة", "classic" to "كلاسيكية", "travel" to "سفر", "science" to "علوم",
        "outdoor" to "طبيعة", "auto" to "سيارات", "relax" to "استرخاء", "public" to "حكومية"
    )

    private fun groupChannels(ctx: Context, channels: List<MediaItem>): List<Section> {
        if (channels.isEmpty()) return emptyList()
        val other = ctx.getString(com.alsaher.tv.R.string.group_other)
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        for (c in channels) {
            val raw = c.group.split(';').firstOrNull()?.trim().orEmpty()
            val name = when {
                raw.isBlank() || raw.equals("undefined", true) -> other
                else -> groupNames[raw.lowercase()] ?: raw
            }
            grouped.getOrPut(name) { ArrayList() }.add(c)
        }
        // المجموعات الصغيرة جداً تُدمج في "أخرى" حتى لا تكثر الصفوف
        val merged = LinkedHashMap<String, MutableList<MediaItem>>()
        for ((k, v) in grouped) {
            val target = if (v.size < 3 && grouped.size > 6) other else k
            merged.getOrPut(target) { ArrayList() }.addAll(v)
        }
        return merged.entries
            .sortedWith(compareBy<Map.Entry<String, MutableList<MediaItem>>>({ it.key == other }, { -it.value.size }))
            .map { Section(it.key, it.value.sortedBy { ch -> ch.title.lowercase() }) }
    }

    private fun headersOf(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val out = HashMap<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.optString(k)
            if (v.isNotBlank()) out[k] = v
        }
        return out
    }

    private fun objects(arr: JSONArray?): List<JSONObject> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun parseJson(text: String?): JSONObject? {
        if (text.isNullOrBlank()) return null
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            Log.w(TAG, "invalid catalog json", e)
            null
        }
    }

    private fun readAsset(ctx: Context): String? = try {
        ctx.assets.open(ASSET_CATALOG).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (e: Exception) {
        null
    }

    /** مسح كل النسخ المحفوظة (يستخدم عند "تحديث المحتوى" لإجبار تنزيل جديد). */
    fun clearCache(context: Context) = SourceCache(context.applicationContext).clear()
}
