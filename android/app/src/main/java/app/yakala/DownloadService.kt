package app.yakala

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** İndirme sürerken uygulama arka plana atılsa bile sistemin süreci kapatmasını önler. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        ServiceCompat.startForeground(this, 1, build(Downloads.items.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!watching) {
            watching = true
            scope.launch {
                Downloads.items.collect { items ->
                    if (items.none { it.status == Status.RUNNING }) {
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        post(this@DownloadService, 1, build(items))
                        delay(700)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    // Android 15+: dataSync servisleri günde 6 saatle sınırlı.
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun build(items: List<Item>): Notification {
        val active = items.filter { it.status == Status.RUNNING }
        val percent = if (active.isEmpty()) 0 else active.map { it.progress.percent }.average().toInt()
        return NotificationCompat.Builder(this, "indirme")
            .setSmallIcon(R.drawable.ic_notify).setColor(Downloads.accent.color.toArgb())
            .setContentTitle(if (active.size > 1) "${active.size} video iniyor" else "Video iniyor")
            .setContentText(active.singleOrNull()?.title)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true).setSilent(true).setContentIntent(openApp(this)).build()
    }

    companion object {
        private fun openApp(c: Context) = PendingIntent.getActivity(c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

        private fun channels(c: Context) {
            c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
                NotificationChannel("indirme", "Süren indirmeler", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel("bitti", "Biten indirmeler", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("duyuru", "Duyurular ve yeni sürümler", NotificationManager.IMPORTANCE_DEFAULT),
            ))
        }

        private fun post(c: Context, id: Int, n: Notification) {
            if (android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) NotificationManagerCompat.from(c).notify(id, n)
        }

        fun notifyNews(c: Context, id: Int, title: String, body: String) {
            channels(c)
            post(c, id, NotificationCompat.Builder(c, "duyuru").setSmallIcon(R.drawable.ic_notify).setColor(Downloads.accent.color.toArgb())
                .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true).setContentIntent(openApp(c)).build())
        }

        fun notifyDone(c: Context, id: String, title: String) {
            if (MainActivity.visible) return
            channels(c)
            post(c, id.hashCode(), NotificationCompat.Builder(c, "bitti").setSmallIcon(R.drawable.ic_notify).setColor(Downloads.accent.color.toArgb())
                .setContentTitle("Video indi").setContentText(title).setAutoCancel(true).setContentIntent(openApp(c)).build())
        }
    }
}
