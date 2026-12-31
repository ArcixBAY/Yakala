package app.yakala

import android.content.Context
import android.webkit.CookieManager
import java.io.File
import java.util.UUID

/** done: giriş yapıldığını gösteren çerez. */
enum class Site(val id: String, val title: String, val url: String, val domains: List<String>, val done: String) {
    INSTAGRAM("instagram", "Instagram", "https://www.instagram.com/accounts/login/", listOf("instagram.com"), "sessionid"),
    THREADS("threads", "Threads", "https://www.threads.com/login", listOf("threads.com", "instagram.com"), "sessionid"),
    TIKTOK("tiktok", "TikTok", "https://www.tiktok.com/login", listOf("tiktok.com"), "sessionid"),
    X("x", "X (Twitter)", "https://x.com/i/flow/login", listOf("x.com"), "auth_token"),
    FACEBOOK("facebook", "Facebook", "https://m.facebook.com/login", listOf("facebook.com"), "c_user"),
    YOUTUBE("youtube", "YouTube", "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Fapp%3Dm%26next%3D%252F", listOf("youtube.com"), "LOGIN_INFO"),
    REDDIT("reddit", "Reddit", "https://www.reddit.com/login/", listOf("reddit.com"), "reddit_session");

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

object Accounts {
    private fun cookies(domain: String): List<Pair<String, String>> =
        CookieManager.getInstance().getCookie("https://www.$domain/").orEmpty().split(";").mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i).trim() to it.substring(i + 1).trim()
        }

    fun signedIn(site: Site) = site.domains.any { d -> cookies(d).any { it.first == site.done && it.second.isNotEmpty() } }

    /** Çerezleri yt-dlp'nin okuduğu biçimde geçici dosyaya yazar; iş bitince silinmelidir. */
    fun cookieFile(context: Context, login: String?): File? {
        val site = Site.of(login) ?: return null
        if (!signedIn(site)) return null
        val rows = site.domains.flatMap { d -> cookies(d).map { (k, v) -> ".$d\tTRUE\t/\tTRUE\t0\t$k\t$v" } }
        return File(context.cacheDir, "c-${UUID.randomUUID()}.txt").apply {
            writeText("# Netscape HTTP Cookie File\n\n" + rows.joinToString("\n", postfix = "\n"))
        }
    }

    fun signOut(site: Site) {
        val cm = CookieManager.getInstance()
        for (d in site.domains) for ((name, _) in cookies(d)) for (dom in listOf("", "; Domain=.$d", "; Domain=.www.$d")) {
            cm.setCookie("https://www.$d/", "$name=; Max-Age=0; Path=/; Secure$dom")
        }
        cm.flush()
    }
}
