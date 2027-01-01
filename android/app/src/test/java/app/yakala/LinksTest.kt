package app.yakala

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class LinksTest {
    @Test fun sharedCases() {
        val cases = JSONArray(File("../../shared/link-cases.json").readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val text = c.getString("text")
            val got = Links.parse(text)
            if (c.optBoolean("none")) { assertNull(text, got); continue }
            assertEquals(text, if (c.isNull("platform")) null else c.getString("platform"), got!!.platform)
            assertEquals(text, c.getBoolean("ask"), got.ask)
            if (c.has("url")) assertEquals(c.getString("url"), got.url)
        }
        assertEquals(36, cases.length())
    }

    @Test fun ownErrorCodes() {
        assertEquals("login", explainError("WARNING: x\nERROR: [instagram:story:tek] 1: YKL_SESSION HTTP 200 /").code)
        assertEquals("gone", explainError("ERROR: [x] 1: YKL_STORY_GONE yt-dlp: You need to log in").code)
        assertEquals("novideo", explainError("ERROR: [x] 1: YKL_PHOTO").code)
    }

    @Test fun progressNeverGoesBack() {
        val m = ProgressMeter()
        assertEquals(45f, m.read("YKLP|50|100|NA|1000|3|137|none|NA|NA").percent, .1f)
        assertEquals(90f, m.read("YKLP|100|100|NA|1000|0|137|none|NA|NA").percent, .1f)
        assertEquals(90f, m.read("YKLP|1|100|NA|1000|9|140|mp4a|NA|NA").percent, .1f)
        assertEquals(99f, m.read("YKLP|100|100|NA|NA|0|140|mp4a|NA|NA").percent, .1f)
    }
}
