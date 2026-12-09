package com.alsaher.tv.data

import android.net.Uri
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

/**
 * مصدر تلقائي للأفلام والمسلسلات من Internet Archive (archive.org).
 * المحتوى هناك من الملكية العامة ومسموح بعرضه مجاناً، ويتم جلب الجديد تلقائياً.
 */
object ArchiveOrg {

    fun searchUrl(query: String, sort: String, rows: Int): String =
        "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "description")
            .addQueryParameter("fl[]", "year")
            .addQueryParameter("sort[]", sort)
            .addQueryParameter("rows", rows.coerceIn(1, 300).toString())
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()
            .toString()

    fun thumbnail(identifier: String) = "https://archive.org/services/img/" + Uri.encode(identifier)

    fun parseSearch(text: String, kind: Kind, group: String): List<MediaItem> {
        val docs = JSONObject(text).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val out = ArrayList<MediaItem>(docs.length())
        for (i in 0 until docs.length()) {
            val d = docs.optJSONObject(i) ?: continue
            val id = flat(d.opt("identifier")).trim()
            if (id.isEmpty()) continue
            val title = flat(d.opt("title")).trim().ifBlank { id }
            val year = flat(d.opt("year")).trim().take(4).ifBlank { null }
            val prefix = if (kind == Kind.SERIES) "ias:" else "iam:"
            out.add(
                MediaItem(
                    id = prefix + id,
                    kind = kind,
                    title = title,
                    description = flat(d.opt("description")).take(1500),
                    poster = thumbnail(id),
                    backdrop = thumbnail(id),
                    year = year,
                    archiveId = id,
                    group = group
                )
            )
        }
        return out
    }

    private fun flat(v: Any?): String = when (v) {
        null -> ""
        JSONObject.NULL -> ""
        is JSONArray -> (0 until v.length()).joinToString(" ") { v.optString(it) }
        else -> v.toString()
    }

    private class VideoFile(
        val name: String,
        val title: String,
        val derivative: Boolean,
        val original: String
    )

    /** يجلب ملفات الفيديو (mp4) لعنصر معيّن: كل ملف = حلقة أو جزء. */
    fun resolveVideos(identifier: String): List<Episode> {
        val json = JSONObject(Net.getText("https://archive.org/metadata/" + Uri.encode(identifier)))
        val files = json.optJSONArray("files") ?: return emptyList()
        val candidates = ArrayList<VideoFile>()
        for (i in 0 until files.length()) {
            val o = files.optJSONObject(i) ?: continue
            val name = o.optString("name")
            if (!name.lowercase().endsWith(".mp4")) continue
            candidates.add(
                VideoFile(
                    name = name,
                    title = o.optString("title"),
                    derivative = o.optString("source") == "derivative",
                    original = o.optString("original")
                )
            )
        }
        // نفس الفيديو قد يكون موجوداً كأصل وكنسخة محوّلة، نختار المحوّلة لأنها أخف وأضمن تشغيلاً
        val byKey = LinkedHashMap<String, VideoFile>()
        for (f in candidates) {
            val key = if (f.derivative && f.original.isNotBlank()) f.original else f.name
            val existing = byKey[key]
            if (existing == null || (f.derivative && !existing.derivative)) byKey[key] = f
        }
        return byKey.values
            .sortedWith(Comparator { a, b -> naturalCompare(a.name, b.name) })
            .map { f ->
                Episode(
                    title = f.title.ifBlank { prettify(f.name) },
                    url = "https://archive.org/download/" + Uri.encode(identifier) + "/" +
                        f.name.split('/').joinToString("/") { Uri.encode(it) }
                )
            }
    }

    private fun prettify(fileName: String): String =
        fileName.substringAfterLast('/')
            .replace(Regex("(?i)\\.(ia\\.)?mp4$"), "")
            .replace('_', ' ')
            .replace('.', ' ')
            .trim()

    /** ترتيب طبيعي: حلقة 2 قبل حلقة 10. */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
