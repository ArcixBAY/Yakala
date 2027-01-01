package app.yakala

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

const val FEED_FILES = "https://github.com/ArcixBAY/Yakala/releases/download/"

data class AppUpdate(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)
data class News(val id: String, val title: String, val body: String)
data class FeedInfo(val update: AppUpdate? = null, val news: List<News> = emptyList())

fun newerVersion(a: String, b: String): Boolean {
    val (x, y) = listOf(a, b).map { v -> v.split('.').map { it.toIntOrNull() ?: 0 } }
    for (i in 0..2) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
    return false
}

/** yayin/durum.json içinden bu cihazı ilgilendirenleri çıkarır. PC karşılığı: lib/feed.js. today: "2027-01-01" */
fun readFeed(data: JSONObject, version: String, target: String, today: String, base: String = FEED_FILES): FeedInfo {
    fun JSONObject.text(key: String, max: Int) = if (isNull(key)) "" else optString(key).trim().take(max)
    val release = data.optJSONObject("surum")
    val file = release?.optJSONObject("dosyalar")?.optJSONObject(target)
    val update = if (release == null || file == null) null else
        AppUpdate(release.text("no", 20), release.text("yenilikler", 500), file.text("url", 500), file.optLong("boyut"), file.text("sha256", 100))
            .takeIf {
                Regex("\\d+\\.\\d+\\.\\d+").matches(it.version) && newerVersion(it.version, version) && it.url.startsWith(base) &&
                    Regex("[0-9a-f]{64}").matches(it.sha256) && it.size > 0
            }
    val news = mutableListOf<News>()
    fun add(id: String, d: JSONObject) { if (id.isNotEmpty() && d.text("baslik", 100).isNotEmpty()) news += News(id, d.text("baslik", 100), d.text("metin", 1000)) }
    val day = Regex("\\d{4}-\\d\\d-\\d\\d")
    // Özel günler: her yıl aynı gün olanlar "gun" (ay-gün), tarihi değişenler "bas" ve "bit" ile yazılır.
    val calendar = data.optJSONArray("takvim")
    for (i in 0 until (calendar?.length() ?: 0)) {
        val t = calendar?.optJSONObject(i) ?: continue
        val id = t.text("id", 50)
        val (from, to) = t.text("bas", 20) to t.text("bit", 20)
        if (id.isEmpty()) continue
        if (t.text("gun", 5) == today.drop(5)) { if (t.text("ilk", 20) <= today) add("$id-${today.take(4)}", t) }
        else if (day.matches(from) && day.matches(to) && today in from..to) add(id, t)
    }
    data.optJSONObject("duyuru")?.let { d -> if (day.matches(d.text("bitis", 20)) && today <= d.text("bitis", 20)) add(d.text("id", 60), d) }
    return FeedInfo(update, news)
}

/** Yeni sürüm ve duyurular: açılışta ve arka planda birkaç saatte bir denetlenir. */
object Feed {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("yakala", Context.MODE_PRIVATE) }
    private var lastCheck = 0L
    private var laterVersion by mutableStateOf("") // "Sonra" denince uygulama yeniden açılana kadar sorma

    private var info by mutableStateOf(FeedInfo())
    private var newsOnState by mutableStateOf<Boolean?>(null)
    private var closedState by mutableStateOf<String?>(null)
    /** İndirme yüzdesi; indirilmiyorsa null. */
    var progress by mutableStateOf<Int?>(null)
        private set
    var problem by mutableStateOf("")
        private set

    var newsOn: Boolean
        get() = newsOnState ?: prefs.getBoolean("newsOn", true)
        set(v) { newsOnState = v; prefs.edit { putBoolean("newsOn", v) } }
    var askedNotifications: Boolean
        get() = prefs.getBoolean("askedNotifications", false)
        set(v) = prefs.edit { putBoolean("askedNotifications", v) }
    private val closed get() = closedState ?: prefs.getString("newsClosed", "").orEmpty()
    val update: AppUpdate? get() = info.update
    val updateCard: AppUpdate? get() = info.update?.takeIf { it.version != laterVersion }
    private val openNews get() = if (newsOn) closed.split(',').let { c -> info.news.filter { it.id !in c } } else emptyList()
    val newsCard: News? get() = openNews.firstOrNull()

    fun start(context: Context) {
        app = context.applicationContext
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("duyuru", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<FeedWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    fun onOpen() {
        val now = SystemClock.elapsedRealtime()
        if (lastCheck != 0L && now - lastCheck < 30 * 60_000L) return
        lastCheck = now
        scope.launch { check() }
    }

    // Gösterilen ve kapatılan duyuruların kimlikleri, virgülle ayrılmış halde saklanır.
    private fun remember(key: String, id: String): String =
        (prefs.getString(key, "").orEmpty().split(',').filter { it.isNotEmpty() && it != id } + id).takeLast(30).joinToString(",")
            .also { prefs.edit { putString(key, it) } }
    fun closeNews(id: String) { closedState = remember("newsClosed", id) }
    fun later() { laterVersion = info.update?.version.orEmpty() }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "Yakala")
        useCaches = false
    }

    /** İnternet yoksa ya da dosya okunamazsa false. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) {
        val fresh = runCatching {
            val con = open(BuildConfig.FEED_URL)
            try {
                if (con.responseCode != 200) throw IOException("HTTP ${con.responseCode}")
                readFeed(JSONObject(con.inputStream.use { it.readBytes() }.decodeToString()), BuildConfig.VERSION_NAME, target(), LocalDate.now().toString(), BuildConfig.FEED_FILES)
            } finally { con.disconnect() }
        }.getOrElse { return@withContext false }
        info = fresh
        if (fresh.update == null && progress == null) dir().deleteRecursively()
        // Ekran açıkken kart zaten görünüyor; bildirim yalnızca uygulama kapalıyken ve her haber için bir kez.
        // Duyuru gece yarısı telefonu öttürmesin: 9'dan önceyse sonraki denetime kalır.
        if (MainActivity.visible || LocalTime.now().hour >= 9) openNews.forEach { n ->
            notifyOnce("newsShown", n.id) { DownloadService.notifyNews(app, n.id.hashCode(), n.title, n.body) }
        }
        notifyOnce("updateShown", fresh.update?.version) {
            DownloadService.notifyNews(app, 3, "Yakala ${fresh.update?.version} çıktı", "Güncellemek için dokun.")
        }
        true
    }

    private fun notifyOnce(key: String, id: String?, show: () -> Unit) {
        if (id == null || id in prefs.getString(key, "").orEmpty().split(',')) return
        if (!MainActivity.visible) show()
        remember(key, id)
    }

    /** Kurulu sürümün işlemci türü; farklı türde dosya kurulursa motorun açılmış dosyaları uyuşmaz. */
    private fun target() = when (File(app.applicationInfo.nativeLibraryDir).name) { "arm64" -> "arm64-v8a"; "arm" -> "armeabi-v7a"; else -> "x86_64" }
    private fun dir() = File(app.cacheDir, "guncelleme")

    /** APK'yı indirir, doğrular ve Android'in kurulum ekranını açar. */
    fun install(context: Context) {
        val u = info.update ?: return
        if (progress != null) return
        progress = 0
        problem = ""
        scope.launch {
            val file = File(dir(), "Yakala-${u.version}.apk")
            val ok = runCatching { if (!(file.length() == u.size && sha256(file) == u.sha256)) fetch(u, file) }.isSuccess
            withContext(Dispatchers.Main) {
                progress = null
                if (!ok) problem = "Güncelleme indirilemedi. İnternetini kontrol edip tekrar dene."
                else runCatching {
                    val uri = FileProvider.getUriForFile(app, "app.yakala.dosya", file)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { problem = "Kurulum ekranı açılamadı." }
            }
        }
    }

    private fun fetch(u: AppUpdate, file: File) {
        dir().deleteRecursively()
        dir().mkdirs()
        val hash = MessageDigest.getInstance("SHA-256")
        val con = open(u.url)
        try {
            if (con.responseCode != 200) throw IOException("HTTP ${con.responseCode}")
            var got = 0L
            con.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        got += n
                        if (got > u.size) break
                        hash.update(buf, 0, n)
                        out.write(buf, 0, n)
                        val p = (got * 100 / u.size).toInt()
                        if (p != progress) progress = p
                    }
                }
            }
            if (got != u.size || hash.digest().hex() != u.sha256) throw IOException("dosya doğrulanamadı")
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally { con.disconnect() }
    }

    private fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; hash.update(buf, 0, n) } }
        return hash.digest().hex()
    }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

class FeedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (Feed.check()) Result.success() else Result.retry()
}
