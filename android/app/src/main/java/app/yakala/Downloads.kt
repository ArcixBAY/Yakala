package app.yakala

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

enum class Status { RUNNING, DONE, ERROR }

data class Item(
    val id: String, val url: String, val platform: String, val login: String?, val quality: Quality,
    val title: String, val thumbnail: String?, val status: Status = Status.RUNNING,
    val progress: Progress = Progress(0f, null, null), val uris: List<String> = emptyList(), val problem: Problem? = null,
    val detail: String = "",
)

/** Bütün indirmeler. Ekran kapansa da yaşar; süreci DownloadService ayakta tutar. */
object Downloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(3)
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val state = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = state
    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("yakala", Context.MODE_PRIVATE) }
    @Volatile private var updating: CompletableDeferred<Boolean>? = null

    var quality: Quality
        get() = Quality.entries.firstOrNull { it.name == prefs.getString("quality", null) } ?: Quality.BEST
        set(v) = prefs.edit { putString("quality", v.name) }
    private var accentState by mutableStateOf<Accent?>(null)
    var accent: Accent
        get() = accentState ?: Accent.entries.firstOrNull { it.name == prefs.getString("accent", null) } ?: Accent.MOR
        set(v) { accentState = v; prefs.edit { putString("accent", v.name) } }
    var lastClip: String
        get() = prefs.getString("lastClip", "").orEmpty()
        set(v) = prefs.edit { putString("lastClip", v) }

    fun start(context: Context) {
        app = context.applicationContext
        state.value = load()
        scope.launch {
            // Yarım kalmış geçici dosyalar
            workDir().deleteRecursively()
            app.cacheDir.listFiles { f -> f.name.startsWith("c-") }?.forEach { it.delete() }
            delay(15_000)
            // Siteler sık değiştiği için motor günde bir kez, boştayken güncellenir.
            if (running() == 0 && System.currentTimeMillis() - prefs.getLong("lastUpdate", 0) > 24 * 3600_000L) updateEngine()
        }
    }

    private fun workDir() = File(app.cacheDir, "indirilen")
    fun running() = state.value.count { it.status == Status.RUNNING }

    suspend fun updateEngine(): Boolean {
        updating?.let { return it.await() }
        val mine = CompletableDeferred<Boolean>().also { updating = it }
        val ok = Engine.update()
        if (ok) prefs.edit { putLong("lastUpdate", System.currentTimeMillis()) }
        updating = null
        mine.complete(ok)
        return ok
    }

    fun add(link: Link, quality: Quality, info: VideoInfo?) {
        val item = Item(
            id = UUID.randomUUID().toString(), url = link.url, platform = link.platform ?: Links.hostOf(link.url), login = link.login,
            quality = quality, title = info?.title ?: link.url, thumbnail = info?.thumbnail,
        )
        state.update { listOf(item) + it }
        ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        scope.launch { slots.withPermit { run(item) } }
    }

    private suspend fun run(item: Item) {
        val dir = File(workDir(), item.id)
        var cookies: File? = null
        try {
            updating?.await()
            if (item.id in cancelled) return
            dir.mkdirs()
            cookies = Accounts.cookieFile(app, item.login)
            val files = Engine.download(item.url, item.quality, dir, cookies, item.id) { p -> change(item.id) { it.copy(progress = p) } }
            val uris = files.map { publish(it, item.quality.audio).toString() }
            val name = files.first().name.replace(Regex(" \\[[^\\]]*]\\.\\w+$"), "")
            change(item.id) { it.copy(status = Status.DONE, uris = uris, title = if (it.title == it.url) name else it.title) }
            DownloadService.notifyDone(app, item.id, state.value.firstOrNull { it.id == item.id }?.title ?: name)
        } catch (_: YoutubeDL.CanceledException) {
            // kullanıcı iptal etti
        } catch (e: Exception) {
            if (item.id !in cancelled) {
                val problem = (e as? EngineException)?.problem ?: explainError(e.toString())
                change(item.id) { it.copy(status = Status.ERROR, problem = problem, detail = ((e as? EngineException)?.detail ?: e.toString()).takeLast(1500)) }
            }
        } finally {
            cookies?.delete()
            dir.deleteRecursively()
            if (cancelled.remove(item.id)) state.update { l -> l.filterNot { it.id == item.id } }
            store()
        }
    }

    fun cancel(id: String) {
        cancelled += id
        Engine.cancel(id)
        state.update { l -> l.filterNot { it.id == id } }
    }

    fun remove(id: String) { state.update { l -> l.filterNot { it.id == id } }; store() }

    fun retry(item: Item) {
        remove(item.id)
        add(Link(item.url, item.platform, item.login, true), item.quality,
            VideoInfo(item.title, null, null, item.thumbnail, false).takeIf { item.title != item.url })
    }

    private fun change(id: String, f: (Item) -> Item) = state.update { l -> l.map { if (it.id == id) f(it) else it } }

    /** Dosyayı galeride görünecek şekilde Movies/Yakala ya da Music/Yakala altına taşır. */
    private suspend fun publish(file: File, audio: Boolean): Uri {
        val mime = when (file.extension.lowercase()) {
            "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"
            "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; else -> if (audio) "audio/mpeg" else "video/mp4"
        }
        val kind = mime.substringBefore('/')
        val folder = when (kind) { "audio" -> Environment.DIRECTORY_MUSIC; "image" -> Environment.DIRECTORY_PICTURES; else -> Environment.DIRECTORY_MOVIES }
        if (Build.VERSION.SDK_INT >= 29) {
            val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
            val table = when (kind) {
                "audio" -> MediaStore.Audio.Media.getContentUri(volume)
                "image" -> MediaStore.Images.Media.getContentUri(volume)
                else -> MediaStore.Video.Media.getContentUri(volume)
            }
            val cr = app.contentResolver
            val uri = cr.insert(table, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Yakala")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: throw IOException("MediaStore")
            try {
                (cr.openOutputStream(uri) ?: throw IOException("MediaStore")).use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: IOException) {
                cr.delete(uri, null, null)
                throw e
            }
            return uri
        }
        @Suppress("DEPRECATION")
        val target = File(Environment.getExternalStoragePublicDirectory(folder), "Yakala/${file.name}")
        target.parentFile?.mkdirs()
        file.copyTo(target, overwrite = true)
        return suspendCoroutine { c ->
            MediaScannerConnection.scanFile(app, arrayOf(target.path), arrayOf(mime)) { _, uri -> c.resume(uri ?: Uri.EMPTY) }
        }
    }

    // ---------- liste kaydı ----------
    @Synchronized private fun store() {
        val list = JSONArray()
        state.value.filter { it.status != Status.RUNNING }.take(100).forEach {
            list.put(JSONObject().put("id", it.id).put("url", it.url).put("platform", it.platform).put("login", it.login)
                .put("quality", it.quality.name).put("title", it.title).put("thumbnail", it.thumbnail).put("status", it.status.name)
                .put("uris", JSONArray(it.uris)).put("code", it.problem?.code).put("message", it.problem?.message).put("detail", it.detail))
        }
        prefs.edit { putString("items", list.toString()) }
    }

    private fun load(): List<Item> = runCatching {
        val list = JSONArray(prefs.getString("items", "[]"))
        (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            fun s(k: String) = if (o.has(k)) o.getString(k) else null
            val uris = o.getJSONArray("uris")
            Item(o.getString("id"), o.getString("url"), o.getString("platform"), s("login"), Quality.valueOf(o.getString("quality")),
                o.getString("title"), s("thumbnail"), Status.valueOf(o.getString("status")),
                uris = (0 until uris.length()).map { uris.getString(it) }, problem = s("code")?.let { Problem(it, s("message").orEmpty()) }, detail = s("detail").orEmpty())
        }
    }.getOrDefault(emptyList())
}
