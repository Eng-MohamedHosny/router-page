package io.github.engmohamedhosny.routerpage.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseParserTest {

    private fun release(
        tag: String,
        apk: String? = "RouterPage-x-android.apk",
        draft: Boolean = false,
        prerelease: Boolean = false,
        body: String = "\"Fixes\\r\\n- one\"",
    ): String {
        val assets = listOfNotNull(
            """{"name":"router-page-debug.apk","browser_download_url":"https://example.invalid/$tag/debug.apk"}""",
            apk?.let { """{"name":"$it","browser_download_url":"https://example.invalid/$tag/$it"}""" },
        )
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"body":$body,
            "html_url":"https://example.invalid/releases/$tag","assets":[${assets.joinToString(",")}]}"""
    }

    private fun list(vararg releases: String) = releases.joinToString(",", "[", "]")

    @Test
    fun picks_the_highest_version_code_whatever_the_order() {
        val json = list(release("android-v0.1.0"), release("android-v0.3.0"), release("android-v0.2.10"))
        assertEquals(
            UpdateInfo(
                versionName = "0.3.0",
                versionCode = 300,
                notes = "Fixes\n- one",
                apkUrl = "https://example.invalid/android-v0.3.0/RouterPage-x-android.apk",
                pageUrl = "https://example.invalid/releases/android-v0.3.0",
            ),
            ReleaseParser.parse(json, currentVersionCode = 1),
        )
    }

    @Test
    fun the_running_version_or_a_newer_one_is_up_to_date() {
        val json = list(release("android-v0.1.0"))
        assertEquals(UpdateResult.UpToDate, ReleaseParser.read(json, 100))
        assertEquals(UpdateResult.UpToDate, ReleaseParser.read(json, 101))
        assertEquals(UpdateResult.UpToDate, ReleaseParser.read("[]", 1))
    }

    @Test
    fun ignores_drafts_prereleases_and_other_tags() {
        val json = list(
            release("android-v9.0.0", draft = true),
            release("android-v8.0.0", prerelease = true),
            release("desktop-v7.0.0"),
            release("mobile-debug-20261129-2"),
            release("android-v6"),
            release("android-v6.0.0-beta"),
            release("android-v6.0.0+99"),
            release("android-v0.1.2"),
        )
        assertEquals(102, ReleaseParser.parse(json, 1)?.versionCode)
    }

    @Test
    fun a_release_without_the_android_apk_offers_nothing_older_included() {
        val json = list(release("android-v0.2.0", apk = null), release("android-v0.1.0"))
        assertNull(ReleaseParser.parse(json, 1))
        assertEquals(UpdateResult.UpToDate, ReleaseParser.read(json, 1))
    }

    @Test
    fun only_https_links_are_offered() {
        val json = list(release("android-v0.2.0")).replace("https://", "http://")
        assertNull(ReleaseParser.parse(json, 1))
    }

    @Test
    fun malformed_answers_are_null() {
        for (bad in listOf("", "<html>", "[{", "{\"message\":\"API rate limit exceeded\"}", "null", "7")) {
            assertNull(bad, ReleaseParser.parse(bad, 1))
            assertEquals(bad, UpdateResult.Failed, ReleaseParser.read(bad, 1))
        }
        assertNull(ReleaseParser.parse("[1,null,\"x\",{}]", 1))
    }

    @Test
    fun long_or_missing_notes() {
        val long = list(release("android-v1.0.0", body = "\"${"a".repeat(2000)}\""))
        val notes = ReleaseParser.parse(long, 1)!!.notes
        assertEquals(400, notes.length)
        assertTrue(notes.endsWith("…"))

        val tall = list(release("android-v1.0.0", body = "\"${"line\\n".repeat(30)}\""))
        assertEquals(9, ReleaseParser.parse(tall, 1)!!.notes.lines().size)

        assertEquals("", ReleaseParser.parse(list(release("android-v1.0.0", body = "null")), 1)!!.notes)
    }

    private fun checker(fetch: (String) -> String?, repo: String = "owner/releases") =
        UpdateChecker(repo, currentVersionCode = 1, fetch = fetch, dispatcher = Dispatchers.Unconfined)

    @Test
    fun the_checker_asks_for_twenty_releases_of_its_repo() = runBlocking {
        val asked = mutableListOf<String>()
        val result = checker({ asked += it; list(release("android-v1.0.0")) }).check()
        assertEquals(listOf("https://api.github.com/repos/owner/releases/releases?per_page=20"), asked)
        assertTrue(result is UpdateResult.Available)
    }

    @Test
    fun the_checker_fails_silently() = runBlocking {
        assertEquals(UpdateResult.Failed, checker({ throw IOException("offline") }).check())
        assertEquals(UpdateResult.Failed, checker({ throw SecurityException() }).check())
        assertEquals(UpdateResult.Failed, checker({ null }).check())
        assertEquals(UpdateResult.Failed, checker({ error("must not be asked") }, repo = "").check())
    }
}
