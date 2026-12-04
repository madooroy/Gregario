package com.madooroy.gregario.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test fun `a later tag is newer`() {
        assertTrue(UpdateCheck.newer("0.1.0", "v0.1.1"))
        assertTrue(UpdateCheck.newer("0.1.0", "0.2"))
        assertTrue(UpdateCheck.newer("0.1.9", "v0.1.10"))
        assertTrue(UpdateCheck.newer("0.1.0", "v0.1.1-test"))
    }

    @Test fun `the same or an older tag is not`() {
        assertFalse(UpdateCheck.newer("0.1.0", "v0.1.0"))
        assertFalse(UpdateCheck.newer("0.1.0", "0.1"))
        assertFalse(UpdateCheck.newer("0.2.0", "v0.1.9"))
        assertFalse(UpdateCheck.newer("0.1.0", "test-build"))
    }

    private val body = "**New in 0.1.11:**\n\n" +
        "- Ramp tests: steps may go past 200% FTP (up to 300%), so TrainerRoad's ramp rides as it is. Other workouts keep the limit.\n" +
        "- Ride chart: steps above 130% FTP show their real height.\n\n" +
        "**New in 0.1.10:**\n\n- Older news.\n\n**Install:** download `Gregario.apk` below."

    @Test fun `notes are the first sentences of the newest list only`() {
        assertEquals(listOf(
            "Ramp tests: steps may go past 200% FTP (up to 300%), so TrainerRoad's ramp rides as it is.",
            "Ride chart: steps above 130% FTP show their real height.",
        ), UpdateCheck.notes(body))
        assertEquals(emptyList<String>(), UpdateCheck.notes("No list here."))
        assertEquals(1, UpdateCheck.notes(body, max = 1).size)
    }

    @Test fun `a long note is cut`() {
        val n = UpdateCheck.notes("**New in 1:**\n- " + "word ".repeat(60)).single()
        assertTrue(n.length <= 140 && n.endsWith("…"))
    }

    @Test fun `a release brings its apk, checksum and notes`() {
        val json = """[{"draft": false, "prerelease": true, "tag_name": "v0.1.12-test",
            "html_url": "https://github.com/madooroy/Gregario/releases/tag/v0.1.12-test",
            "body": ${org.json.JSONObject.quote(body)},
            "assets": [
              {"name": "Gregario-v0.1.12-test.apk", "browser_download_url": "https://github.com/madooroy/Gregario/releases/download/v0.1.12-test/Gregario-v0.1.12-test.apk", "size": 1, "digest": "sha256:00"},
              {"name": "Gregario.apk", "browser_download_url": "https://github.com/madooroy/Gregario/releases/download/v0.1.12-test/Gregario.apk", "size": 1185000, "digest": "sha256:64CE3300287B809363EFC0F301AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"}
            ]}]"""
        val r = UpdateCheck.parse(json)!!
        assertEquals("0.1.12", r.version)
        assertTrue(r.test)
        assertEquals("https://github.com/madooroy/Gregario/releases/download/v0.1.12-test/Gregario.apk", r.apkUrl)
        assertEquals(1185000L, r.apkSize)
        assertEquals("64ce3300287b809363efc0f301aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", r.sha256)
        assertEquals(2, r.notes.size)
    }

    @Test fun `an apk from anywhere else is not offered`() {
        val json = """[{"tag_name": "v9.0", "assets": [{"name": "Gregario.apk", "browser_download_url": "https://example.com/Gregario.apk", "size": 5}]}]"""
        val r = UpdateCheck.parse(json)!!
        assertNull(r.apkUrl)
    }

    @Test fun `an apk without a checksum is not offered`() {
        val json = """[{"tag_name": "v9.0", "assets": [{"name": "Gregario.apk", "browser_download_url": "https://github.com/madooroy/Gregario/releases/download/v9.0/Gregario.apk", "size": 5}]}]"""
        assertNull(UpdateCheck.parse(json)!!.apkUrl)
    }
}
