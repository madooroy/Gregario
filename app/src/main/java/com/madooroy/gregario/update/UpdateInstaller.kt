package com.madooroy.gregario.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * About's Download and install button: downloads the release's Gregario.apk and hands it to Android's installer, so updating is
 * two taps on the tablet (Download and install, then Install), with no computer and no browser (a Peloton has none).
 *
 * Android asks the rider, the first time, to allow Gregario to install apps. Before handing the file over, Gregario checks
 * the size and the SHA-256 GitHub lists for it, then (as Grupetto's updater does) that it is Gregario, the release's version,
 * newer than this one and signed with this Gregario's key. The checksum comes from the same GitHub release as the file; the
 * key is the one only the real builds carry, so a bad release says so here instead of failing in Android's installer.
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
            verify(context, file, r.version)
            return file
        } catch (e: Exception) {
            file.delete(); throw e
        } finally { c.disconnect() }
    }

    /** Throws with a reason unless [apk] is a newer Gregario [version] signed with this Gregario's key. */
    private fun verify(context: Context, apk: File, version: String) {
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, signingFlag)
        val update = pm.getPackageArchiveInfo(apk.path, signingFlag) ?: error("The download isn't an app Android can read")
        if (update.packageName != context.packageName) error("The download isn't Gregario")
        if (update.versionName != version) error("The download is version ${update.versionName}, not $version")
        if (PackageInfoCompat.getLongVersionCode(update) <= PackageInfoCompat.getLongVersionCode(installed))
            error("The download isn't newer than this Gregario")
        // The download must carry this Gregario's key, now or in its key history (so a planned key change still updates).
        val mine = signers(installed, current = true)
        if (mine.isEmpty() || !signers(update, current = false).containsAll(mine))
            error("The download isn't signed like this Gregario (a different build or key)")
    }

    // Both: on Android 9-12 a downloaded APK's signingInfo comes back empty (Dec 8, Bike+ on Android 10 refused 0.1.21
    // as "not signed like this Gregario"); GET_SIGNATURES fills [PackageInfo.signatures] everywhere, as Grupetto's updater uses.
    @Suppress("DEPRECATION")
    private val signingFlag get() =
        PackageManager.GET_SIGNATURES or (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)

    /** The signers: signingInfo's when Android filled it (with the key history when not [current]), else signatures. */
    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo, current: Boolean): Set<String> {
        val info = if (Build.VERSION.SDK_INT >= 28) p.signingInfo else null
        val now = info?.apkContentsSigners?.toList().orEmpty().ifEmpty { p.signatures?.toList().orEmpty() }
        val sigs = if (current || info == null || info.hasMultipleSigners()) now
            else now + info.signingCertificateHistory?.toList().orEmpty()
        return sigs.map { it.toCharsString() }.toSet()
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
