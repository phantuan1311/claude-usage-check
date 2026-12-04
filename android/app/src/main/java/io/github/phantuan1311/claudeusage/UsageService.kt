package io.github.phantuan1311.claudeusage

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.concurrent.Executors

/**
 * Dịch vụ nền: khi màn hình bật thì cập nhật theo nhịp đã chọn (60s/30s, tự giãn khi bị 429),
 * khi mở khoá máy thì cập nhật ngay, khi tắt màn hình thì dừng hẳn.
 */
class UsageService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    @Volatile
    private var busy = false

    private val tick = Runnable { runRefresh(Store.intervalSec(this) * 1000L - 2_000) }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> handler.removeCallbacks(tick)
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> runRefresh(5_000)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startFg()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (!Store.serviceEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        runRefresh(5_000)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
        }
        io.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startFg() {
        val n = Notifier.build(this)
        if (Build.VERSION.SDK_INT >= 34) startForeground(Notifier.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notifier.ID, n)
    }

    private fun runRefresh(minGapMs: Long) {
        handler.removeCallbacks(tick)
        if (busy) return
        busy = true
        io.execute {
            try {
                UsageRepo.refresh(applicationContext, minGapMs)
            } finally {
                busy = false
                handler.post { scheduleNext() }
            }
        }
    }

    private fun scheduleNext() {
        handler.removeCallbacks(tick)
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isInteractive) handler.postDelayed(tick, UsageRepo.nextDelayMs(this))
    }

    companion object {
        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, UsageService::class.java))
            } catch (e: Exception) {
                // Android có thể chặn khởi động dịch vụ nền trong một số tình huống, bỏ qua.
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, UsageService::class.java))
            Notifier.cancel(c)
        }
    }
}
