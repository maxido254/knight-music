package knight

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Runs while songs are being downloaded or uploaded, so the phone does not stop the work when the screen
 * turns off or the app is left. It holds the processor and Wi-Fi awake and shows one quiet notification.
 */
class WorkService : Service() {
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("work", "Downloads and uploads", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "work")
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("K-night Admin")
            .setContentText("Downloading and adding songs").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(7, note)
        if (cpu == null) {
            cpu = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "knight:work").apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
            @Suppress("DEPRECATION")
            wifi = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "knight:work").apply { setReferenceCounted(false); acquire() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cpu?.takeIf { it.isHeld }?.release()
        wifi?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}
