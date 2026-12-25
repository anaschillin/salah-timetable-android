package io.github.anaschillin.salah.ui

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreviewUpdaterTest {
    private fun release(tag: String, id: Int, draft: Boolean = false, checksum: Boolean = true): String {
        val hash = if (checksum) """,{"name":"salah-timetable-android-preview.apk.sha256","state":"uploaded","id":${id + 1}}""" else ""
        return """{"tag_name":"$tag","prerelease":true,"draft":$draft,"assets":[{"name":"salah-timetable-android-preview.apk","state":"uploaded","id":$id}$hash]}"""
    }
    @Test fun selectsNewestNumericVersionAndRun() {
        val releases = listOf(release("preview-0.2.9-poc-preview-1-1", 1), release("preview-0.2.27-poc-preview-2-1", 2),
            release("preview-0.2.27-poc-preview-3-1", 3), release("preview-0.2.30-poc-preview-4-1", 4, draft = true),
            release("preview-0.2.31-poc-preview-5-1", 5, checksum = false))
        val chosen = PreviewUpdater.candidate(JSONArray(releases.joinToString(",", "[", "]")), "0.2.26-poc-preview")
        assertEquals(3L, chosen?.apk)
    }
    @Test fun rejectsEqualOlderAndUnknownChannels() {
        val releases = JSONArray(listOf(release("preview-0.2.26-poc-preview-1-1", 1),
            release("preview-0.2.25-poc-preview-2-1", 2), release("v99.0.0", 3)).joinToString(",", "[", "]"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26-poc-preview"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26"))
    }
}
