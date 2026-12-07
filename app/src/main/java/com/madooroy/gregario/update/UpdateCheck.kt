package com.madooroy.gregario.update

import java.net.HttpURLConnection
import java.net.URL

/**
 * "New version available": asks GitHub for Gregario's newest release (test builds included) and compares its tag
 * with this build's version. Sends nothing about the rider; GitHub sees only that a tablet asked.
 */
object UpdateCheck {
    const val RELEASES = "https://github.com/madooroy/Gregario/releases"
    private const val API = "https://api.github.com/repos/madooroy/Gregario/releases?per_page=10"

    /**
     * A release: [apkUrl], [apkSize] and [sha256] are its Gregario.apk (null/0 when it has none), [notes] the first
     * lines of its "New in" list, shown in About so the rider sees what the update brings.
     */
    data class Release(
        val version: String, val url: String, val test: Boolean,
        val apkUrl: String? = null, val apkSize: Long = 0, val sha256: String? = null, val notes: List<String> = emptyList(),
    )

    /** True when [tag] (v0.1.2, 0.1.2-test…) is a later version than [current] (0.1.0). */
    fun newer(current: String, tag: String): Boolean {
        val a = numbers(current); val b = numbers(tag)
        if (b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return y > x
        }
        return false
    }

    private fun numbers(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").takeWhile { it.isDigit() || it == '.' }
            .split('.').mapNotNull { it.toIntOrNull() }

    /** The newest published (non-draft) release in GitHub's JSON list, or null. */
    fun parse(json: String): Release? = runCatching {
        val list = org.json.JSONArray(json)
        (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { !it.optBoolean("draft") }?.let {
            val assets = it.optJSONArray("assets")
            // Offered only when it can be checked: GitHub's SHA-256 and size (review: no checksum, no check).
            val apk = assets?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i) } }
                ?.firstOrNull { a -> a.optString("name") == "Gregario.apk" }
            val sha = apk?.optString("digest")?.takeIf { d -> d.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
                ?.takeIf { h -> h.length == 64 && h.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            val size = apk?.optLong("size") ?: 0
            val url = apk?.optString("browser_download_url")?.takeIf { u -> u.startsWith("https://github.com/madooroy/Gregario/releases/download/") }
            Release(
                it.getString("tag_name").trimStart('v', 'V').substringBefore('-'), it.optString("html_url", RELEASES), it.optBoolean("prerelease"),
                apkUrl = url.takeIf { sha != null && size > 0 },
                apkSize = size,
                sha256 = sha,
                notes = notes(it.optString("body")),
            )
        }
    }.getOrNull()

    /**
     * The first bullets of a release text's "**New in x:**" list (at most [max]), each cut to its first sentence and
     * stripped of markdown. Empty when the text has no such list.
     */
    fun notes(body: String, max: Int = 5): List<String> {
        val lines = body.lines().map { it.trim() }
        val start = lines.indexOfFirst { it.startsWith("**New in") }
        if (start < 0) return emptyList()
        val out = mutableListOf<String>()
        for (l in lines.drop(start + 1)) {
            if (l.startsWith("- ")) out += l.removePrefix("- ").replace("**", "").replace("`", "").let(::firstSentence)
            else if (out.isNotEmpty() || l.isNotEmpty()) break     // the list ended (blank lines before it are skipped)
            if (out.size == max) break
        }
        return out
    }

    private fun firstSentence(s: String): String {
        val end = Regex("""\.(\s|$)""").find(s)?.range?.first
        val t = if (end != null) s.substring(0, end + 1) else s
        return if (t.length <= 140) t else t.take(139).trimEnd() + "…"
    }

    /** Blocking: call off the main thread. Null when offline or GitHub doesn't answer. */
    fun fetch(): Release? = runCatching {
        val c = URL(API).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try { if (c.responseCode == 200) parse(c.inputStream.bufferedReader().readText()) else null } finally { c.disconnect() }
    }.getOrNull()
}
