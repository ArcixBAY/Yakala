package app.yakala

import android.Manifest
import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** "Bu videoyu indirmek ister misin?" penceresinin durumu. */
data class Ask(val link: Link, val info: VideoInfo? = null, val problem: Problem? = null, val loading: Boolean = true)

class MainModel : ViewModel() {
    var ask by mutableStateOf<Ask?>(null)
        private set
    private var process: String? = null

    fun open(link: Link, context: android.content.Context) {
        dismiss()
        val started = Ask(link)
        ask = started
        val id = UUID.randomUUID().toString().also { process = it }
        val app = context.applicationContext
        viewModelScope.launch {
            val cookies = withContext(Dispatchers.IO) { Accounts.cookieFile(app, link.login) }
            val result = withContext(Dispatchers.IO) { runCatching { Engine.info(link.url, cookies, id) }.also { cookies?.delete() } }
            if (process != id) return@launch // bu arada başka link soruldu ya da pencere kapandı
            process = null
            result.onSuccess { ask = started.copy(info = it, loading = false) }
                .onFailure { e ->
                    if (e !is YoutubeDL.CanceledException) {
                        ask = started.copy(problem = (e as? EngineException)?.problem ?: explainError(e.toString()), loading = false)
                    }
                }
        }
    }

    fun dismiss() {
        val p = process
        process = null
        ask = null
        if (p != null) viewModelScope.launch(Dispatchers.IO) { Engine.cancel(p) }
    }
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<MainModel>()
    private var afterLogin: (() -> Unit)? = null
    private var afterPermission: (() -> Unit)? = null

    private val login = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) afterLogin?.invoke()
        afterLogin = null
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Bildirim izni verilmese de indirme çalışır; eski Android'de depolama izni yoksa hata listede görünür.
        afterPermission?.invoke()
        afterPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) fromShare(intent)
        setContent {
            val accent = Downloads.accent
            // Durum çubuğu simgeleri üst şeridin rengine uymalı: koyu yazılı renkte koyu, diğerlerinde beyaz.
            LaunchedEffect(accent) {
                enableEdgeToEdge(statusBarStyle = if (accent.on == Color.White) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0))
            }
            LaunchedEffect(Unit) { askNotifications() }
            YakalaTheme(accent) {
                MainScreen(
                    ask = model.ask,
                    onLink = { model.open(it, this) },
                    onDismiss = model::dismiss,
                    onDownload = ::download,
                    onLogin = ::signIn,
                    readClipboard = ::clipboardText,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); fromShare(intent) }
    override fun onStart() { super.onStart(); visible = true; Feed.onOpen() }
    override fun onStop() { visible = false; super.onStop() }

    // Android panoyu yalnızca pencere odaktayken okutuyor; bu yüzden onResume değil burası.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboard()
    }

    private fun checkClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val desc = cm.primaryClipDescription ?: return
        if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return
        // Zaman damgası aynıysa bu kopya zaten soruldu; içeriği okuyup sistem uyarısı çıkarmaya gerek yok.
        val stamp = desc.timestamp.toString()
        if (stamp == Downloads.lastClip) return
        val link = Links.parse(clipboardText())
        Downloads.lastClip = stamp
        if (link != null && link.ask) model.open(link, this)
    }

    private fun clipboardText(): String =
        getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()

    private fun fromShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        Links.parse(intent.getStringExtra(Intent.EXTRA_TEXT))?.let { model.open(it, this) }
    }

    /** Duyurular ulaşabilsin diye bildirim izni ilk açılışta bir kez istenir. */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Feed.askedNotifications) return
        Feed.askedNotifications = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun signIn(site: Site, then: () -> Unit) {
        afterLogin = then
        // Eski oturum dururken giriş ekranı açılır açılmaz "giriş yapıldı" sanılıp kapanırdı.
        if (Accounts.signedIn(site)) Accounts.signOut(site)
        login.launch(Intent(this, LoginActivity::class.java).putExtra("site", site.id))
    }

    private fun download(ask: Ask) {
        model.dismiss()
        val go = { Downloads.add(ask.link, Downloads.quality, ask.info) }
        val wanted = when {
            Build.VERSION.SDK_INT >= 33 -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT <= 28 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        if (wanted == null || ContextCompat.checkSelfPermission(this, wanted) == PackageManager.PERMISSION_GRANTED) go()
        else { afterPermission = go; permission.launch(wanted) }
    }

    companion object { @Volatile var visible = false }
}
