package app.yakala

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

enum class Quality(val label: String, val args: List<String>, val audio: Boolean = false) {
    BEST("En iyi (1080p)", video("res:1080")),
    HD("HD (720p)", video("res:720")),
    SMALL("Küçük boyut (480p)", video("res:480")),
    MAX("En yüksek (2K/4K)", video("res")),
    AUDIO("Sadece ses (MP3)", listOf("-f", "ba/b", "-x", "--audio-format", "mp3", "--audio-quality", "0"), true),
}

private fun video(res: String) = listOf("-S", "$res,vcodec:h264,acodec:m4a", "--merge-output-format", "mp4")

data class Problem(val code: String, val message: String)
data class VideoInfo(val title: String, val uploader: String?, val duration: Double?, val thumbnail: String?, val live: Boolean)
class EngineException(val problem: Problem, val detail: String) : Exception(problem.message)

/** Kendi eklentilerimizin (shared/plugins) verdiği hata kodları. */
private val ownErrors = mapOf(
    "YKL_LOGIN" to Problem("login", "Instagram hikâyeleri giriş yapmadan göstermiyor."),
    "YKL_SESSION" to Problem("login", "Instagram oturumu geçersiz. Yeniden giriş yap."),
    "YKL_CHECKPOINT" to Problem("blocked", "Instagram doğrulama istiyor. Instagram uygulamasını açıp onayla, sonra tekrar dene."),
    "YKL_PHOTO" to Problem("novideo", "Bu hikâye fotoğraf, video değil."),
    "YKL_STORY_GONE" to Problem("gone", "Hikâye açılamadı. Süresi dolmuş ya da hesap gizli olabilir."),
    "YKL_SHARE_DEAD" to Problem("gone", "Bu paylaşım linki artık çalışmıyor."),
)

/** Ham yt-dlp hatasını kısa bir Türkçe açıklamaya çevirir. pc/lib/engine.js ile aynı kurallar. */
fun explainError(stderr: String, signedIn: Boolean = false): Problem {
    val line = stderr.lines().lastOrNull { it.startsWith("ERROR") } ?: stderr.trim()
    Regex("YKL_[A-Z_]+").find(line)?.let { ownErrors[it.value] }?.let { return it }
    fun has(re: String) = Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(line)
    return when {
        has("not a bot|sign in|log ?in|login|cookies|logged.in|empty media response|age.restricted|confirm your age|NSFW|private") ->
            Problem("login", if (signedIn) "Giriş yapılmış ama site videoyu vermedi. Yeniden giriş yapmayı dene." else "Bu video giriş yapmadan açılmıyor.")
        has("no video|There is no video|No media|no formats|Requested format") -> Problem("novideo", "Bu bağlantıda indirilebilir video bulunamadı.")
        has("Unsupported URL|is not a valid URL") -> Problem("unsupported", "Bu site ya da bağlantı türü desteklenmiyor.")
        has("DRM") -> Problem("drm", "Bu video kopya korumalı (DRM), indirilemiyor.")
        has("not available in your country|geo|your location") -> Problem("geo", "Bu video bulunduğun ülkede açık değil.")
        has("unavailable|removed|deleted|HTTP Error 404|does not exist") -> Problem("gone", "Video silinmiş ya da artık yayında değil.")
        has("429|rate.?limit") -> Problem("rate", "Site kısa süreliğine engelledi. Birkaç dakika sonra tekrar dene.")
        has("No space left") -> Problem("disk", "Telefonda yer kalmadı.")
        has("getaddrinfo|resolve|timed out|Connection|network|proxy|No address") -> Problem("network", "Bağlanılamadı. İnternetini kontrol edip tekrar dene.")
        else -> Problem("other", "İndirilemedi. Tekrar dene; olmazsa motoru güncelle.")
    }
}

data class Progress(val percent: Float, val speed: Double?, val eta: Long?)

/** Video ve ses ayrı ayrı iner; ikisini tek ve hiç geri gitmeyen bir yüzdeye çevirir. */
class ProgressMeter {
    private var top = 0f

    fun read(line: String): Progress {
        val f = line.split("|")
        fun num(i: Int) = f.getOrNull(i)?.toDoubleOrNull()
        val total = num(2) ?: num(3)
        val items = maxOf(num(9) ?: 1.0, 1.0)
        var part = if (total != null && total > 0) minOf((num(1) ?: 0.0) / total, 1.0) else 0.0
        if (f.getOrNull(7) == "none") part *= 0.9
        val overall = ((num(8) ?: 1.0) - 1 + part) / items * 100
        top = maxOf(top, minOf(overall, 99.0).toFloat())
        return Progress(top, num(4), num(5)?.toLong())
    }
}

object Engine {
    private const val PROGRESS = "download:YKLP|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s" +
        "|%(progress.speed)s|%(progress.eta)s|%(info.format_id)s|%(info.acodec)s|%(info.playlist_index)s|%(info.n_entries)s"

    private val ready = CompletableDeferred<Unit>()
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private lateinit var app: Context
    private lateinit var plugins: File

    /** İlk açılışta Python ve ffmpeg açılır; birkaç saniye sürebildiği için arka planda yapılır. */
    fun start(context: Context) {
        app = context.applicationContext
        plugins = File(app.filesDir, "plugins")
        thread(name = "engine-init") {
            runCatching {
                copyAssets("plugins", plugins)
                YoutubeDL.init(app)
                FFmpeg.init(app)
            }.onSuccess { ready.complete(Unit) }
                .onFailure { ready.completeExceptionally(EngineException(Problem("other", "İndirme motoru açılamadı. Uygulamayı yeniden başlat."), it.toString())) }
        }
    }

    private fun copyAssets(path: String, target: File) {
        val children = app.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            app.assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else children.forEach { copyAssets("$path/$it", File(target, it)) }
    }

    private fun request(url: String, cookies: File?) = YoutubeDLRequest(url).apply {
        addOption("--ignore-config")
        addOption("--no-playlist")
        addOption("--color", "never")
        addOption("--plugin-dirs", plugins.absolutePath)
        addOption("--socket-timeout", 20)
        addOption("--retries", 5)
        if (cookies != null) addOption("--cookies", cookies.absolutePath)
    }

    private fun failure(e: Exception, signedIn: Boolean): EngineException =
        e as? EngineException ?: EngineException(explainError(e.message.orEmpty(), signedIn), e.message.orEmpty())

    /** Bloklar; arka plan iş parçacığında çağrılmalı. */
    suspend fun info(url: String, cookies: File?, processId: String): VideoInfo {
        awaitReady(processId)
        try {
            val req = request(url, cookies).addOption("-J").addOption("--playlist-end", 1).addOption("--no-warnings")
            val out = YoutubeDL.execute(req, processId).out
            val data = JSONObject(out.substring(out.indexOf('{')))
            val first = data.optJSONArray("entries")?.optJSONObject(0) ?: data
            val thumbs = first.optJSONArray("thumbnails")
            return VideoInfo(
                title = first.text("title") ?: data.text("title") ?: url,
                uploader = first.text("uploader") ?: first.text("channel") ?: data.text("uploader"),
                duration = first.optDouble("duration").takeIf { !it.isNaN() && it > 0 },
                thumbnail = first.text("thumbnail") ?: thumbs?.optJSONObject(thumbs.length() - 1)?.text("url"),
                live = first.optBoolean("is_live"),
            )
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: Exception) {
            throw failure(e, cookies != null)
        }
    }

    suspend fun download(url: String, quality: Quality, dir: File, cookies: File?, processId: String, onProgress: (Progress) -> Unit): List<File> {
        awaitReady(processId)
        val meter = ProgressMeter()
        val req = request(url, cookies).apply {
            quality.args.chunkedOptions().forEach { (k, v) -> if (v == null) addOption(k) else addOption(k, v) }
            addOption("--newline")
            addOption("--progress")
            addOption("--progress-template", PROGRESS)
            addOption("--no-simulate")
            addOption("--print", "after_move:YKLF|%(filepath)s")
            addOption("--no-mtime")
            addOption("--windows-filenames")
            addOption("--playlist-end", 20)
            addOption("--concurrent-fragments", 4)
            // Sabit blok: yt-dlp'nin kendi ayarı yavaş işlemcide bloğu 1 bayta kadar küçültüp takılabiliyor.
            addOption("--buffer-size", "64K")
            addOption("--no-resize-buffer")
            addOption("--progress-delta", "0.3")
            addOption("-o", "${dir.absolutePath}/%(title).80B [%(id).40B].%(ext)s")
        }
        var error: Exception? = null
        val files = LinkedHashSet<File>()
        try {
            YoutubeDL.execute(req, processId) { _, _, line ->
                if (line.startsWith("YKLP|")) onProgress(meter.read(line))
                else if (line.startsWith("YKLF|")) files += File(line.removePrefix("YKLF|").trim())
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
        // Galeride bir öğe hata verse bile inenleri başarı say.
        val done = files.filter { it.isFile }
        if (done.isEmpty()) throw failure(error ?: Exception("no video"), cookies != null)
        return done
    }

    /** Süreç henüz başlamadıysa hiç başlatmaz, başladıysa durdurur. Çağıranı bekletmez. */
    fun cancel(processId: String) {
        cancelled += processId
        thread(name = "cancel") {
            // Süreç tam bu sırada başlıyor olabilir; kütüphanenin listesine girene kadar birkaç kez dene.
            repeat(20) {
                if (runCatching { YoutubeDL.destroyProcessById(processId) }.getOrDefault(false)) return@thread
                Thread.sleep(250)
            }
        }
    }

    private suspend fun awaitReady(processId: String) {
        ready.await()
        if (processId in cancelled) throw YoutubeDL.CanceledException()
    }

    suspend fun update(): Boolean {
        ready.await()
        return runCatching { YoutubeDL.updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE) }.isSuccess
    }

    suspend fun version(): String {
        ready.await()
        return runCatching { YoutubeDL.version(app) }.getOrNull() ?: BuildConfig.YTDLP_VERSION
    }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifBlank { null }

    private fun List<String>.chunkedOptions(): List<Pair<String, String?>> {
        val out = mutableListOf<Pair<String, String?>>()
        for (a in this) if (a.startsWith("-")) out += a to null else out[out.lastIndex] = out.last().first to a
        return out
    }
}
