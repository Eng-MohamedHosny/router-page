package io.github.engmohamedhosny.routerpage.update

import io.github.engmohamedhosny.routerpage.signin.Json

/** A newer release than the one that is running. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    /** The release's text, shortened. May be empty. */
    val notes: String,
    val apkUrl: String,
    val pageUrl: String,
)

sealed interface UpdateResult {
    data class Available(val info: UpdateInfo) : UpdateResult

    data object UpToDate : UpdateResult

    /** No answer, or one that cannot be read. */
    data object Failed : UpdateResult
}

/**
 * Reads GitHub's list of releases. Pure: no network, no Android.
 *
 * An Android release is tagged `android-v<major>.<minor>.<patch>` and carries an asset ending in
 * `-android.apk` (`docs/mobile/updater-notes.md`). Its versionCode is major * 10000 + minor * 100 + patch,
 * as in `app/build.gradle.kts`. Drafts, prereleases and other tags are ignored.
 */
object ReleaseParser {
    private val TAG = Regex("""android-v([0-9]{1,3})\.([0-9]{1,2})\.([0-9]{1,2})""")
    private const val APK_SUFFIX = "-android.apk"
    private const val NOTES_CHARS = 400
    private const val NOTES_LINES = 8

    /** The update in [json] over [currentVersionCode], or null: none, or [json] cannot be read. */
    fun parse(json: String, currentVersionCode: Int): UpdateInfo? =
        (read(json, currentVersionCode) as? UpdateResult.Available)?.info

    fun read(json: String, currentVersionCode: Int): UpdateResult {
        val releases = Json.parseOrNull(json) as? List<*> ?: return UpdateResult.Failed
        val newest = releases.mapNotNull(::androidRelease).maxByOrNull { it.versionCode }
        if (newest == null || newest.versionCode <= currentVersionCode) return UpdateResult.UpToDate
        // a newest release without its APK or page offers nothing; an older one is not offered instead
        val apkUrl = (newest.fields["assets"] as? List<*>).orEmpty()
            .filterIsInstance<Map<*, *>>()
            .firstOrNull { (it["name"] as? String)?.endsWith(APK_SUFFIX) == true }
            ?.let { httpsUrl(it["browser_download_url"]) }
        val pageUrl = httpsUrl(newest.fields["html_url"])
        if (apkUrl == null || pageUrl == null) return UpdateResult.UpToDate
        return UpdateResult.Available(
            UpdateInfo(
                versionName = newest.versionName,
                versionCode = newest.versionCode,
                notes = shorten(newest.fields["body"] as? String ?: ""),
                apkUrl = apkUrl,
                pageUrl = pageUrl,
            ),
        )
    }

    private class Release(val versionName: String, val versionCode: Int, val fields: Map<*, *>)

    private fun androidRelease(entry: Any?): Release? {
        val fields = entry as? Map<*, *> ?: return null
        if (fields["draft"] == true || fields["prerelease"] == true) return null
        val match = TAG.matchEntire(fields["tag_name"] as? String ?: return null) ?: return null
        val (major, minor, patch) = match.destructured
        val code = major.toInt() * 10000 + minor.toInt() * 100 + patch.toInt()
        return Release("$major.$minor.$patch", code, fields)
    }

    private fun httpsUrl(value: Any?): String? = (value as? String)?.takeIf { it.startsWith("https://") }

    private fun shorten(body: String): String {
        val lines = body.replace("\r", "").trim().lines()
        val kept = lines.take(NOTES_LINES).joinToString("\n").trimEnd()
        return when {
            kept.length > NOTES_CHARS -> {
                // not through the middle of an emoji
                val cut = kept.take(NOTES_CHARS - 1).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
                cut.trimEnd() + "…"
            }
            lines.size > NOTES_LINES -> "$kept\n…"
            else -> kept
        }
    }
}
