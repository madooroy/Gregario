package com.madooroy.gregario.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * About's Download and install button: downloads the release's Gregario.apk and hands it to Android's installer, so updating is
 * two taps on the tablet (Download and install, then Install), with no computer and no browser (a Peloton has none).
 *
 * Android itself refuses an APK not signed like this Gregario, and asks the rider, the first time, to allow
 * Gregario to install apps. Gregario also checks the size and the SHA-256 GitHub lists for the file.
 */
object UpdateInstaller {
    /** Where the download goes (cache/update, emptied before each download; shared with the installer only). */
    fun dir(context: Context) = File(context.cacheDir, "update")

    /** Android 7+ hands an APK to the installer by content link; older tablets update from the release page. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 24

    /** Blocking: call off the main thread. Returns the checked APK, or throws with a reason to show the rider. */
    fun download(context: Context, r: UpdateCheck.Release, progress: (Int) -> Unit): File {
        val url = r.apkUrl ?: error("This release has no Gregario.apk")
        val expected = r.sha256 ?: error("This release has no checksum to check the download against")
        val dir = dir(context).apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "Gregario-${r.version}.apk")
        val c = URL(url).openConnection() as HttpURLConnection      // GitHub answers with a redirect to its file host
        c.connectTimeout = 10_000; c.readTimeout = 20_000; c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) error("GitHub answered ${c.responseCode}")
            val total = r.apkSize.takeIf { it > 0 } ?: c.contentLengthLong
            val sha = MessageDigest.getInstance("SHA-256")
            var done = 0L; var shown = -1
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); sha.update(buf, 0, n); done += n
                        if (total > 0) { val pct = (done * 100 / total).toInt().coerceIn(0, 100); if (pct != shown) { shown = pct; progress(pct) } }
                    }
                }
            }
            if (done != r.apkSize) error("The download was incomplete")
            val hex = sha.digest().joinToString("") { "%02x".format(it) }
            if (hex != expected) error("The download didn't match GitHub's checksum")
            return file
        } catch (e: Exception) {
            file.delete(); throw e
        } finally { c.disconnect() }
    }

    /** Android's installer for [apk]: "Do you want to install an update to this existing application?". */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            // A fresh installer task each time: the first update's "Allow from this source" left Settings' app list in the
            // installer's task, and every later "App installed" showed over it (Marc, Dec 6; a Peloton has no recents
            // screen to clear it).
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
