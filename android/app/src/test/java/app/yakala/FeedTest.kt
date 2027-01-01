package app.yakala

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FeedTest {
    @Test fun sharedCases() {
        val cases = JSONArray(File("../../shared/feed-cases.json").readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = readFeed(c.getJSONObject("feed"), c.getString("version"), "T", c.optString("today", "2027-01-01"))
            fun want(key: String) = if (c.isNull(key)) null else c.getString(key)
            assertEquals(c.getString("name"), want("update"), got.update?.version)
            assertEquals(c.getString("name"), want("news"), got.news.joinToString(",") { it.id }.ifEmpty { null })
        }
    }

    @Test fun publishedFile() { JSONObject(File("../../yayin/durum.json").readText()) }
}
