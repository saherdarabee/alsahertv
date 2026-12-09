package com.alsaher.tv.update

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.alsaher.tv.BuildConfig
import com.alsaher.tv.R
import com.alsaher.tv.data.Config
import com.alsaher.tv.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * التحديث التلقائي للتطبيق نفسه:
 * يقرأ آخر إصدار (Release) من مستودع GitHub، وإذا كان رقمه أكبر من النسخة الحالية
 * يعرض نافذة تحديث، ينزّل ملف APK ويفتح شاشة التثبيت.
 */
object AppUpdater {

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String
    )

    @Volatile private var checkedThisSession = false

    @Throws(IOException::class)
    fun latest(): Release? {
        val text = Net.getText(
            "https://api.github.com/repos/${Config.GITHUB_REPO}/releases/latest",
            mapOf("Accept" to "application/vnd.github+json")
        )
        val o = JSONObject(text)
        val tag = o.optString("tag_name")
        val code = tag.filter { it.isDigit() }.toIntOrNull() ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        var apk: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                apk = a.optString("browser_download_url")
                break
            }
        }
        val apkUrl = apk?.takeIf { it.isNotBlank() } ?: return null
        return Release(code, o.optString("name").ifBlank { tag }, apkUrl, o.optString("body"))
    }

    /**
     * @param manual true عند ضغط المستخدم على "فحص التحديث" (تظهر رسائل النتيجة).
     */
    fun check(activity: FragmentActivity, manual: Boolean) {
        if (!Config.isRepoConfigured) {
            if (manual) toast(activity, R.string.update_not_configured)
            return
        }
        if (!manual && checkedThisSession) return
        checkedThisSession = true

        activity.lifecycleScope.launch {
            val release = try {
                withContext(Dispatchers.IO) { latest() }
            } catch (e: Exception) {
                Log.w(TAG, "update check failed", e)
                null
            }
            if (activity.isFinishing) return@launch
            when {
                release == null -> if (manual) toast(activity, R.string.update_check_failed)
                release.versionCode <= BuildConfig.VERSION_CODE -> if (manual) toast(activity, R.string.up_to_date)
                else -> showDialog(activity, release)
            }
        }
    }

    private fun showDialog(activity: FragmentActivity, release: Release) {
        val notes = release.notes.trim().ifBlank { activity.getString(R.string.update_default_notes) }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_available, release.versionName))
            .setMessage(notes.take(1200))
            .setPositiveButton(R.string.update_now) { _, _ -> downloadAndInstall(activity, release) }
            .setNegativeButton(R.string.later, null)
            .show()
    }

    private fun downloadAndInstall(activity: FragmentActivity, release: Release) {
        val density = activity.resources.displayMetrics.density
        val pad = (24 * density).toInt()
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = false
        }
        val label = TextView(activity).apply {
            text = "0%"
            gravity = Gravity.CENTER
            textSize = 18f
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(label)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.downloading_update)
            .setView(box)
            .setCancelable(false)
            .show()

        activity.lifecycleScope.launch {
            val file = try {
                withContext(Dispatchers.IO) {
                    download(activity.applicationContext, release) { p ->
                        activity.runOnUiThread {
                            bar.progress = p
                            label.text = "$p%"
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                null
            }
            try {
                dialog.dismiss()
            } catch (e: Exception) {
                Log.w(TAG, "dismiss failed", e)
            }
            if (file == null) {
                toast(activity, R.string.update_download_failed)
            } else {
                install(activity, file)
            }
        }
    }

    @Throws(IOException::class)
    private fun download(ctx: Context, release: Release, onProgress: (Int) -> Unit): File {
        val base = if (Build.VERSION.SDK_INT < 24) (ctx.externalCacheDir ?: ctx.cacheDir) else ctx.cacheDir
        val dir = File(base, "updates").apply { mkdirs() }
        val prefix = "alsaher-${release.versionCode}"
        dir.listFiles()?.forEach { if (!it.name.startsWith(prefix)) it.delete() }
        val out = File(dir, "$prefix.apk")
        val done = File(dir, "$prefix.done")
        if (out.exists() && done.exists() && out.length() > 0) {
            onProgress(100)
            return out
        }
        done.delete()
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", Config.USER_AGENT).build()
        Net.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty body")
            val total = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(out).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var sum = 0L
                    var last = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        sum += read
                        if (total > 0) {
                            val p = ((sum * 100) / total).toInt()
                            if (p != last) {
                                last = p
                                onProgress(p)
                            }
                        }
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT < 24) out.setReadable(true, false)
        done.createNewFile()
        return out
    }

    fun install(activity: Activity, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            try {
                toast(activity, R.string.allow_unknown_sources)
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName))
                )
                return
            } catch (e: ActivityNotFoundException) {
                // بعض الرسيفرات لا تحتوي هذه الشاشة؛ نكمل ونترك النظام يتصرف
            }
        }
        val uri = if (Build.VERSION.SDK_INT >= 24) {
            FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", file)
        } else {
            Uri.fromFile(file)
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "install intent failed", e)
            toast(activity, R.string.install_failed)
        }
    }

    private fun toast(ctx: Context, res: Int) {
        Toast.makeText(ctx, res, Toast.LENGTH_LONG).show()
    }

    private const val TAG = "AppUpdater"
}
