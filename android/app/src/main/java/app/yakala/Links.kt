package app.yakala

import java.net.URI

/** Panodan bulunan link. [ask]: "indirmek ister misin?" diye sormaya değer bir video linki mi. */
data class Link(val url: String, val platform: String?, val login: String?, val ask: Boolean)

/** Kurallar pc/lib/links.js ile aynıdır; ikisi de shared/link-cases.json ile sınanır. */
object Links {
    private class Rule(val name: String, val hosts: List<String>, path: String, val login: String? = null) {
        val path = Regex(path)
    }

    private const val ANY = "^/[^/]+"
    private val rules = listOf(
        Rule("YouTube Shorts", listOf("youtube.com"), "^/shorts/[\\w-]+", "youtube"),
        Rule("YouTube", listOf("youtube.com"), "^/(watch$|live/|clip/|embed/)", "youtube"),
        Rule("YouTube", listOf("youtu.be"), ANY, "youtube"),
        Rule("Instagram", listOf("instagram.com"), "^/(?:[^/]+/)?(reel|reels|p|tv|stories|share)/[^/]+", "instagram"),
        Rule("Threads", listOf("threads.net", "threads.com"), "^/(@[^/]+/post|t)/[^/]+", "threads"),
        Rule("TikTok", listOf("vm.tiktok.com", "vt.tiktok.com"), ANY, "tiktok"),
        Rule("TikTok", listOf("tiktok.com"), "^/(@[^/]+/video|t|v|embed)/[^/]+", "tiktok"),
        Rule("X (Twitter)", listOf("x.com", "twitter.com"), "^/(?:[^/]+|i/web)/status/\\d+", "x"),
        Rule("Facebook", listOf("fb.watch"), ANY, "facebook"),
        Rule("Facebook", listOf("facebook.com", "fb.com"), "^/(watch|reel|share|story\\.php|video\\.php|[^/]+/(videos|posts)|groups)", "facebook"),
        Rule("Reddit", listOf("redd.it"), ANY, "reddit"),
        Rule("Reddit", listOf("reddit.com"), "/(comments|s)/[^/]+", "reddit"),
        Rule("Pinterest", listOf("pin.it"), ANY),
        Rule("Pinterest", listOf("pinterest.com", "pinterest.co.uk", "pinterest.de", "pinterest.fr"), "^/pin/[^/]+"),
        Rule("Snapchat", listOf("snapchat.com"), "^/(spotlight|t|@[^/]+/spotlight)/[^/]+"),
        Rule("Bluesky", listOf("bsky.app"), "/post/[^/]+"),
        Rule("LinkedIn", listOf("linkedin.com"), "^/(posts|feed/update|learning)/[^/]+"),
        Rule("Twitch", listOf("clips.twitch.tv"), ANY),
        Rule("Twitch", listOf("twitch.tv"), "/(clip|videos|v)/[^/]+"),
        Rule("Kick", listOf("kick.com"), "/(videos|clips)/[^/]+"),
        Rule("Vimeo", listOf("vimeo.com"), "/\\d+"),
        Rule("Dailymotion", listOf("dai.ly"), ANY),
        Rule("Dailymotion", listOf("dailymotion.com"), "^/video/[^/]+"),
        Rule("VK", listOf("vk.com", "vkvideo.ru", "vk.ru"), "(video|clip)-?\\d+"),
        Rule("OK.ru", listOf("ok.ru"), "^/(video|live)/[^/]+"),
        Rule("Tumblr", listOf("tumblr.com"), "/\\d{6,}"),
        Rule("Telegram", listOf("t.me"), "^/(?:s/)?[^/]+/\\d+"),
        Rule("Bilibili", listOf("b23.tv"), ANY),
        Rule("Bilibili", listOf("bilibili.com"), "^/(video|bangumi)/[^/]+"),
        Rule("Likee", listOf("likee.video", "likee.com"), "/(video|v)/[^/]+"),
        Rule("Rumble", listOf("rumble.com"), "^/(v|embed/)[^/]+"),
        Rule("Streamable", listOf("streamable.com"), ANY),
        Rule("9GAG", listOf("9gag.com"), "^/gag/[^/]+"),
        Rule("Imgur", listOf("imgur.com"), ANY),
        Rule("Weibo", listOf("weibo.com", "weibo.cn"), ANY),
    )

    private val urlPattern = Regex("https?://[^\\s<>\"'`]+", RegexOption.IGNORE_CASE)
    private val trailing = Regex("[).,;!?\\]}…]+$")
    // Bazı linklerde URI'nin kabul etmediği karakterler (|, Türkçe harf...) olabiliyor; o yüzden elle bölünür.
    private val parts = Regex("^https?://(?:[^/?#@]*@)?([^/?#:]+)(?::\\d+)?([^?#]*)", RegexOption.IGNORE_CASE)

    fun parse(text: String?): Link? {
        val raw = urlPattern.find(text.orEmpty().take(5000))?.value?.replace(trailing, "") ?: return null
        val match = parts.find(raw) ?: return null
        val host = match.groupValues[1].lowercase()
        val path = match.groupValues[2]
        val same = rules.filter { r -> r.hosts.any { host == it || host.endsWith(".$it") } }
        if (same.isEmpty()) return Link(raw, null, null, false)
        val exact = same.firstOrNull { it.path.containsMatchIn(path) }
        val rule = exact ?: same.last()
        return Link(raw, rule.name, rule.login, exact != null)
    }

    fun hostOf(url: String): String = runCatching { URI(url).host }.getOrNull()?.removePrefix("www.") ?: "Video"
}
