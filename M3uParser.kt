package com.alsaher.tv.data

/** قارئ لقوائم القنوات بصيغة M3U / M3U8 (مثل قوائم iptv-org). */
object M3uParser {

    data class Entry(
        val name: String,
        val logo: String?,
        val group: String,
        val url: String,
        val headers: Map<String, String>
    )

    private val attrRegex = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
    private val bracketTags = Regex("\\s*\\[[^\\]]*]")

    fun parse(text: String): List<Entry> {
        val out = ArrayList<Entry>()
        var name: String? = null
        var logo: String? = null
        var group = ""
        var headers = HashMap<String, String>()

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = HashMap<String, String>()
                    for (m in attrRegex.findAll(line)) {
                        attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
                    }
                    logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    group = attrs["group-title"].orEmpty()
                    val comma = nameComma(line)
                    name = if (comma >= 0) line.substring(comma + 1).trim() else attrs["tvg-name"]
                    headers = HashMap()
                    attrs["http-user-agent"]?.takeIf { it.isNotBlank() }?.let { headers["User-Agent"] = it }
                    attrs["http-referrer"]?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
                }
                line.startsWith("#EXTVLCOPT", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "")
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim()
                    if (value.isNotEmpty()) {
                        when (key) {
                            "http-user-agent" -> headers["User-Agent"] = value
                            "http-referrer", "http-referer" -> headers["Referer"] = value
                            "http-origin" -> headers["Origin"] = value
                        }
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    if (line.startsWith("http", ignoreCase = true) || line.startsWith("rtmp", ignoreCase = true)) {
                        val clean = (name ?: "").replace(bracketTags, "").trim()
                        val finalName = clean.ifBlank { line.substringAfterLast('/').substringBefore('?') }
                        out.add(Entry(finalName, logo, group, line, headers))
                    }
                    name = null
                    logo = null
                    group = ""
                    headers = HashMap()
                }
            }
        }
        return out
    }

    /** أول فاصلة خارج علامات الاقتباس = بداية اسم القناة. */
    private fun nameComma(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) return i
        }
        return -1
    }
}
