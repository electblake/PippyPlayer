package app.pippyplayer.tv

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GitHubUpdatesTest {
    private fun entry(tag: String, draft: Boolean = false, preview: Boolean = false) =
        JSONObject().put("tag_name", tag).put("body", "Changes for $tag")
            .put("draft", draft).put("prerelease", preview)

    private val latest = entry("v0.60.0").put("assets", JSONArray().put(JSONObject()
        .put("name", "pippyplayer.apk").put("browser_download_url", "https://example.org/0.60.0.apk")
        .put("size", 100)))

    @Test fun pagedHistoryUsesOnlyTheLatestAsset() {
        val pages = mapOf(
            "/latest" to ReleasePage(latest.toString(), false),
            "?per_page=100&page=1" to ReleasePage(JSONArray(listOf(
                latest, entry("v0.58.0"), entry("v0.60.1"), entry("v0.59.1", draft = true),
                entry("v0.59.1-rc1", preview = true)
            )).toString(), true),
            "?per_page=100&page=2" to ReleasePage(JSONArray(listOf(
                entry("v0.59.0"), entry("0.58.0"), entry("v0.57.1"), entry("v0.57.0"), entry("v0.9.0")
            )).toString(), false)
        )
        val release = GitHubUpdates.latest(ReleaseVersion.parse("0.57.0"), pages::getValue)
        assertEquals(listOf("v0.60.0", "v0.59.0", "v0.58.0", "v0.57.1").map {
            ReleaseNotes(it, "Changes for $it")
        }, release.history)
        assertEquals("https://example.org/0.60.0.apk", release.apkUrl)
        assertEquals(100L, release.size)
    }

    @Test fun oneUpdateHasOneHeadingAndCurrentBuildSkipsHistoryRequest() {
        val release = GitHubUpdates.latest(ReleaseVersion.parse("0.59.0")) { path ->
            if (path == "/latest") ReleasePage(latest.toString(), false)
            else ReleasePage(JSONArray().put(latest).put(entry("v0.59.0")).toString(), false)
        }
        assertEquals("v0.60.0", release.history.single().tag)
        for (installed in listOf("0.60.0", "0.61.0")) {
            val current = GitHubUpdates.latest(ReleaseVersion.parse(installed)) { path ->
                assertEquals("/latest", path)
                ReleasePage(latest.toString(), false)
            }
            assertTrue(current.history.isEmpty())
        }
    }
}
