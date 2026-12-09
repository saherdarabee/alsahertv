package com.alsaher.tv.data

import com.alsaher.tv.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object Config {
    val CATALOG_URL: String = BuildConfig.CATALOG_URL
    val GITHUB_REPO: String = BuildConfig.GITHUB_REPO

    /** هل تم ضبط مستودع GitHub (مطلوب للكتالوج البعيد والتحديث التلقائي). */
    val isRepoConfigured: Boolean
        get() = GITHUB_REPO.isNotBlank() && !GITHUB_REPO.startsWith("USERNAME/")

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    /** كل كم ساعة يتم تحديث المحتوى في الخلفية. */
    const val SYNC_HOURS = 6L
}

object Net {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** تنزيل نص من رابط. يرمي IOException عند الفشل. */
    @Throws(IOException::class)
    fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).header("User-Agent", Config.USER_AGENT)
        for ((k, v) in headers) builder.header(k, v)
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $url")
            val body = resp.body ?: throw IOException("Empty body for $url")
            return body.string()
        }
    }
}
