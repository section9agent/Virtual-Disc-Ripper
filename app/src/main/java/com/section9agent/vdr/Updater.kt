package com.section9agent.vdr

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.section9agent.vdr.engine.Http
import com.section9agent.vdr.engine.MiniJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub releases for a newer APK, downloads it and opens the installer. */
object Updater {
    data class Release(val version: String, val apkUrl: String, val notes: String, val pageUrl: String)

    fun newer(a: String, b: String): Boolean {
        val x = a.trimStart('v').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.trimStart('v').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }
            val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        try {
            val r = Http.get("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest",
                "Accept", "application/vnd.github+json")
            if (r.code != 200) return@withContext null
            val j = MiniJson.parse(r.text())
            val tag = MiniJson.s(j, "tag_name") ?: return@withContext null
            val apk = MiniJson.a(j, "assets").firstOrNull { (MiniJson.s(it, "name") ?: "").endsWith(".apk") } ?: return@withContext null
            val rel = Release(tag.trimStart('v'), MiniJson.s(apk, "browser_download_url")!!, MiniJson.s(j, "body") ?: "",
                MiniJson.s(j, "html_url") ?: "")
            if (newer(rel.version, BuildConfig.VERSION_NAME)) rel else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadAndInstall(ctx: Context, rel: Release, progress: (Float) -> Unit) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "VirtualDiscRipper-${rel.version}.apk")
            var url = URL(rel.apkUrl)
            var c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", Http.userAgent)
            var hops = 0
            while (c.responseCode in 301..308 && hops++ < 5) {
                url = URL(url, c.getHeaderField("Location"))
                c = url.openConnection() as HttpURLConnection
            }
            val total = c.contentLengthLong
            c.inputStream.use { ins ->
                FileOutputStream(f).use { os ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
            f
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }
}
