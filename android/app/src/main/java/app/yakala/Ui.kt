package app.yakala

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private val LocalAccent = staticCompositionLocalOf { Accent.MOR }
private val Hot @Composable get() = LocalAccent.current.color
private val OnHot @Composable get() = LocalAccent.current.on
private val Deep @Composable get() = LocalAccent.current.deep

@Composable
fun YakalaTheme(accent: Accent, content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = accent.color, onPrimary = accent.on, background = Color(0xFF131116), surface = Color(0xFF131116), onSurface = Color(0xFFF2EFF5),
        onBackground = Color(0xFFF2EFF5), onSurfaceVariant = Color(0xFFAAA3B3), surfaceVariant = Color(0xFF27232D),
        surfaceContainerLow = Color(0xFF1B181F), outlineVariant = Color(0xFF322E39), error = Color(0xFFFF8F84), tertiary = Color(0xFF7FD6A0),
    ) else lightColorScheme(
        primary = accent.color, onPrimary = accent.on, background = Color.White, surface = Color.White, onSurface = Color(0xFF17151A),
        onBackground = Color(0xFF17151A), onSurfaceVariant = Color(0xFF645F6B), surfaceVariant = Color(0xFFF3F1F5),
        surfaceContainerLow = Color.White, outlineVariant = Color(0xFFE4E0E8), error = Color(0xFFB3201A), tertiary = Color(0xFF1C6B3C),
    )
    CompositionLocalProvider(LocalAccent provides accent) { MaterialTheme(colorScheme = scheme, content = content) }
}

@Composable
fun MainScreen(
    ask: Ask?, onLink: (Link) -> Unit, onDismiss: () -> Unit, onDownload: (Ask) -> Unit,
    onLogin: (Site, () -> Unit) -> Unit, readClipboard: () -> String,
) {
    val items by Downloads.items.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) }

    fun submit() {
        val typed = text.ifBlank { readClipboard() }
        val link = Links.parse(typed)
        message = when {
            link != null -> ""
            typed.isBlank() -> "Panoda link yok. Önce videonun linkini kopyala."
            else -> "Bu bir link değil. Videonun linkini yapıştır."
        }
        text = ""
        if (link != null) onLink(link)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Header(text, message, { text = it; message = "" }, ::submit) { settings = true }
        Cards()
        if (items.isEmpty()) Empty()
        else LazyColumn(contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            items(items, key = { it.id }) { item ->
                Row(item, onLogin)
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
    if (ask != null) AskSheet(ask, onDismiss, onDownload, onLogin)
    if (settings) SettingsSheet({ settings = false }, onLogin)
}

@Composable
private fun Header(text: String, message: String, onText: (String) -> Unit, onSubmit: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Hot).statusBarsPadding().padding(20.dp, 10.dp, 20.dp, 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_notify), null, Modifier.size(30.dp), tint = OnHot)
            Text("Yakala", Modifier.padding(start = 8.dp).weight(1f), color = OnHot, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
            TextButton(onSettings, colors = ButtonDefaults.textButtonColors(contentColor = OnHot)) { Text("Ayarlar", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                text, onText, Modifier.weight(1f).padding(horizontal = 12.dp), singleLine = true,
                textStyle = TextStyle(color = Color(0xFF17151A), fontSize = 16.sp), cursorBrush = SolidColor(Deep),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                decorationBox = { inner -> Box { if (text.isEmpty()) Text("Video linkini yapıştır", color = Color(0xFF6F6A77), fontSize = 16.sp); inner() } },
            )
            Button(onSubmit, Modifier.height(48.dp), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Deep, contentColor = Color.White)) {
                Text(if (text.isBlank()) "Yapıştır" else "İndir", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        if (message.isNotEmpty()) Text(message, Modifier.padding(top = 10.dp), color = OnHot, fontWeight = FontWeight.SemiBold)
    }
}

// ---------- yeni sürüm ve duyuru kartları ----------
@Composable
private fun Cards() {
    val context = LocalContext.current
    val progress = Feed.progress
    if (progress != null) Card("Yakala güncelleniyor", if (progress >= 100) "Kurulum ekranı açılıyor" else "İndiriliyor, %$progress") {
        LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().padding(vertical = 10.dp).height(6.dp), color = Hot,
            trackColor = MaterialTheme.colorScheme.surface, gapSize = 0.dp, drawStopIndicator = {})
    } else Feed.updateCard?.let { u ->
        Card("Yeni sürüm var: ${u.version}. Güncelleyeyim mi?", u.notes) {
            if (Feed.problem.isNotEmpty()) Text(Feed.problem, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button({ Feed.install(context) }, shape = RoundedCornerShape(10.dp)) { Text("Güncelle", fontWeight = FontWeight.Bold) }
                TextButton({ Feed.later() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text("Sonra", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    Feed.newsCard?.let { n ->
        Card(n.title, n.body) {
            TextButton({ Feed.closeNews(n.id) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), contentPadding = PaddingValues(0.dp)) {
                Text("Tamam", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Card(title: String, body: String, actions: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(20.dp, 14.dp, 20.dp, 0.dp).clip(RoundedCornerShape(14.dp)).background(Hot.copy(alpha = .12f)).padding(16.dp, 14.dp, 16.dp, 6.dp)) {
        Text(title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
        if (body.isNotEmpty()) Text(body, Modifier.padding(top = 3.dp), fontSize = 15.sp, lineHeight = 21.sp, color = c.onSurface)
        actions()
    }
}

@Composable
private fun Empty() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp, 72.dp, 32.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Bir video linki kopyala, sonra buraya dön", fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
        Text("Yakala linki kendisi görür ve indirmek isteyip istemediğini sorar. Paylaş menüsünden Yakala'yı da seçebilirsin.",
            textAlign = TextAlign.Center, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text("YouTube, Shorts, Instagram, TikTok, X, Threads, Facebook, Reddit, Pinterest, Snapchat, Twitch, Vimeo ve daha fazlası",
            textAlign = TextAlign.Center, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun clock(sec: Number): String {
    val s = sec.toLong()
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

private fun describe(it: Item): String = when (it.status) {
    Status.RUNNING -> when {
        it.progress.percent >= 99f -> "Birleştiriliyor"
        it.progress.percent <= 0f -> "${it.platform}, hazırlanıyor"
        else -> listOfNotNull(
            "%${it.progress.percent.toInt()}",
            it.progress.speed?.let { b -> if (b > 1e6) "%.1f MB/sn".format(Locale.forLanguageTag("tr"), b / 1e6) else "${(b / 1e3).toInt()} KB/sn" },
            it.progress.eta?.takeIf { e -> e > 0 }?.let { e -> "${clock(e)} kaldı" },
        ).joinToString(", ")
    }
    Status.ERROR -> it.problem?.message ?: "İndirilemedi."
    Status.DONE -> "İndi. ${it.platform}, ${it.quality.label}" + if (it.uris.size > 1) ", ${it.uris.size} dosya" else ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Row(item: Item, onLogin: (Site, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp)) {
        Box(Modifier.size(92.dp, 64.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
            Text(item.platform, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = c.onSurfaceVariant, lineHeight = 15.sp)
            Thumb(item.uris.firstOrNull()?.takeIf { !item.quality.audio }, item.thumbnail)
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(item.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = c.onSurface)
            Text(describe(item), Modifier.padding(top = 2.dp), fontSize = 14.sp,
                color = when (item.status) { Status.ERROR -> c.error; Status.DONE -> c.tertiary; else -> c.onSurfaceVariant })
            if (item.status == Status.RUNNING) LinearProgressIndicator(
                progress = { item.progress.percent / 100f }, Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp), color = Hot, trackColor = c.surfaceVariant,
                gapSize = 0.dp, drawStopIndicator = {})
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when (item.status) {
                    Status.RUNNING -> Small("İptal") { Downloads.cancel(item.id) }
                    Status.DONE -> {
                        Small("Aç") { view(context, item) }
                        Small("Paylaş") { share(context, item) }
                        Small("Listeden sil") { Downloads.remove(item.id) }
                    }
                    Status.ERROR -> {
                        val site = Site.of(item.login)
                        if (item.problem?.code == "login" && site != null) Small("${site.title} hesabına giriş yap") { onLogin(site) { Downloads.retry(item) } }
                        Small("Tekrar dene") { Downloads.retry(item) }
                        Small("Hatayı kopyala") { copyError(context, item, scope) }
                        Small("Listeden sil") { Downloads.remove(item.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Small(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Button(onClick, enabled = enabled, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceVariant, contentColor = c.onSurface)) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun copyError(context: Context, item: Item, scope: CoroutineScope) {
    scope.launch {
        val engine = withContext(Dispatchers.IO) { runCatching { Engine.version() }.getOrDefault("?") }
        val signedIn = Site.of(item.login)?.let { Accounts.signedIn(it) } == true
        val text = listOf("Yakala ${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE}), motor $engine", item.url,
            "Giriş: ${if (signedIn) "var" else "yok"}", item.problem?.message.orEmpty(), item.detail).joinToString("\n")
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("Yakala hata", text))
        // İçindeki link yüzünden "indirmek ister misin?" diye sorma.
        cm.primaryClipDescription?.let { Downloads.lastClip = it.timestamp.toString() }
        Toast.makeText(context, "Hata kopyalandı", Toast.LENGTH_SHORT).show()
    }
}

private fun view(context: Context, item: Item) {
    val uri = Uri.parse(item.uris.first())
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri) ?: "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(context, "Bu dosyayı açacak uygulama yok.", Toast.LENGTH_LONG).show() }
}

private fun share(context: Context, item: Item) {
    val uris = ArrayList(item.uris.map { Uri.parse(it) })
    val type = if (item.quality.audio) "audio/*" else "video/*"
    val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    context.startActivity(Intent.createChooser(intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

// ---------- "indirmek ister misin?" ----------
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AskSheet(ask: Ask, onDismiss: () -> Unit, onDownload: (Ask) -> Unit, onLogin: (Site, () -> Unit) -> Unit) {
    val c = MaterialTheme.colorScheme
    var quality by remember { mutableStateOf(Downloads.quality) }
    val site = Site.of(ask.link.login).takeIf { ask.problem?.code == "login" }
    ModalBottomSheet(onDismiss, Modifier.statusBarsPadding(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow, dragHandle = null) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(210.dp).background(Hot)) {
                Thumb(null, ask.info?.thumbnail)
                if (ask.loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = OnHot)
                Badge(ask.link.platform ?: Links.hostOf(ask.link.url), Modifier.align(Alignment.BottomStart))
                ask.info?.duration?.let { Badge(clock(it), Modifier.align(Alignment.BottomEnd)) }
            }
            Column(Modifier.padding(22.dp, 20.dp)) {
                Text("Bu videoyu indirmek ister misin?", fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
                Text(ask.info?.let { listOfNotNull(it.title, it.uploader).joinToString(" · ") } ?: ask.link.url, Modifier.padding(top = 6.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                val warning = ask.problem?.message ?: if (ask.info?.live == true) "Bu bir canlı yayın; yayın bitene kadar indirme sürer." else null
                if (warning != null) Text(warning, Modifier.padding(top = 8.dp), color = c.error, fontWeight = FontWeight.SemiBold)
                Text("Kalite", Modifier.padding(top = 16.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold, color = c.onSurface)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Quality.entries.forEach { q ->
                        FilterChip(q == quality, { quality = q; Downloads.quality = q }, { Text(q.label) }, shape = RoundedCornerShape(10.dp), border = null,
                            colors = FilterChipDefaults.filterChipColors(containerColor = c.surfaceVariant, labelColor = c.onSurface,
                                selectedContainerColor = c.onSurface, selectedLabelColor = c.surface))
                    }
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val shape = RoundedCornerShape(12.dp)
                    Button(onDismiss, Modifier.weight(1f).height(54.dp), shape = shape,
                        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceVariant, contentColor = c.onSurface)) { Text("Şimdi değil", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                    Button({ if (site != null) onLogin(site) { onDownload(ask) } else onDownload(ask) }, Modifier.weight(1.4f).height(54.dp), shape = shape) {
                        Text(if (site != null) "Giriş yap ve indir" else "İndir", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) =
    Text(text, modifier.padding(12.dp).clip(RoundedCornerShape(7.dp)).background(Deep).padding(9.dp, 3.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

// ---------- ayarlar ----------
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsSheet(onDismiss: () -> Unit, onLogin: (Site, () -> Unit) -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var signedIn by remember { mutableStateOf(Site.entries.filter { Accounts.signedIn(it) }.toSet()) }
    var engine by remember { mutableStateOf("Sürüm okunuyor") }
    var busy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var checking by remember { mutableStateOf(false) }
    var appLine by remember { mutableStateOf("Sürüm ${BuildConfig.VERSION_NAME}") }
    LaunchedEffect(Unit) { engine = runCatching { "Sürüm ${withContext(Dispatchers.IO) { Engine.version() }}" }.getOrDefault("Motor açılamadı") }
    ModalBottomSheet(onDismiss, Modifier.statusBarsPadding(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp, 0.dp, 22.dp, 24.dp)) {
            Text("Ayarlar", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Title("Tema rengi")
            FlowRow(Modifier.padding(top = 4.dp), maxItemsInEachRow = 3) { Accent.entries.forEach { Swatch(it, Modifier.weight(1f)) } }
            Title("Kayıt yeri")
            Note("Videolar galeride “Yakala” albümünde (Movies/Yakala), sesler Music/Yakala klasöründe.")
            Title("Hesaplar")
            Note("Bazı videolar (özellikle Instagram) giriş ister. Girişin yalnızca bu telefonda saklanır.")
            Site.entries.forEach { s ->
                val on = s in signedIn
                Line(if (on) "${s.title}, giriş yapıldı" else s.title, if (on) "Çıkış yap" else "Giriş yap") {
                    if (on) { Accounts.signOut(s); signedIn = signedIn - s } else onLogin(s) { signedIn = signedIn + s }
                }
            }
            Title("Uygulama")
            Line(if (checking) "Denetleniyor" else Feed.update?.let { "Yeni sürüm var: ${it.version}" } ?: appLine, if (Feed.update != null) "Güncelle" else "Denetle", !checking) {
                if (Feed.update != null) { Feed.install(context); onDismiss() }
                else scope.launch {
                    checking = true
                    appLine = if (Feed.check()) "Güncel, sürüm ${BuildConfig.VERSION_NAME}" else "Denetlenemedi. İnternetini kontrol et."
                    checking = false
                }
            }
            Row(Modifier.fillMaxWidth().toggleable(Feed.newsOn, role = Role.Switch) { Feed.newsOn = it }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Duyuruları göster", Modifier.weight(1f).padding(end = 12.dp))
                Switch(Feed.newsOn, null)
            }
            Title("İndirme motoru")
            Line(engine, "Güncelle", !busy) {
                if (Downloads.running() > 0) engine = "Önce süren indirmelerin bitmesini bekle"
                else scope.launch {
                    busy = true
                    engine = "Güncelleniyor"
                    engine = withContext(Dispatchers.IO) { if (Downloads.updateEngine()) "Güncel, sürüm ${Engine.version()}" else "Güncellenemedi. İnternetini kontrol et." }
                    busy = false
                }
            }
            Note("Her gün kendini günceller. Bir site aniden çalışmazsa buradan elle güncelle.")
        }
    }
}

@Composable
private fun Swatch(accent: Accent, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val on = accent == Downloads.accent
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).selectable(on, role = Role.RadioButton) { Downloads.accent = accent }.padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(46.dp).border(3.dp, if (on) c.onSurface else Color.Transparent, CircleShape).padding(6.dp).clip(CircleShape).background(accent.color))
        Text(accent.label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) c.onSurface else c.onSurfaceVariant)
    }
}

@Composable private fun Title(t: String) = Text(t, Modifier.padding(top = 20.dp, bottom = 4.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp)
@Composable private fun Note(t: String) = Text(t, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable private fun Line(label: String, action: String, enabled: Boolean = true, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Small(action, enabled, onClick)
    }

// ---------- kapak resimleri ----------
private val images = LruCache<String, ImageBitmap>(40)

@Composable
private fun Thumb(file: String?, remote: String?) {
    val context = LocalContext.current
    val key = file ?: remote ?: return
    val image by produceState(images.get(key), key) {
        if (value == null) value = withContext(Dispatchers.IO) {
            (file?.let { fromFile(context, it) } ?: remote?.let(::fromWeb))?.also { images.put(key, it) }
        }
    }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

private fun fromFile(context: Context, uri: String): ImageBitmap? = if (Build.VERSION.SDK_INT < 29) null
else runCatching { context.contentResolver.loadThumbnail(Uri.parse(uri), Size(480, 360), null).asImageBitmap() }.getOrNull()

private fun fromWeb(url: String): ImageBitmap? = runCatching {
    val con = URL(url).openConnection() as HttpURLConnection
    con.connectTimeout = 10_000
    con.readTimeout = 10_000
    con.setRequestProperty("User-Agent", "Mozilla/5.0")
    val bytes = con.inputStream.use { it.readBytes() }
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    val opts = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(size.outWidth, size.outHeight) / 540) }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
}.getOrNull()
