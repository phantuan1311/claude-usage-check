package io.github.phantuan1311.claudeusage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Khởi động lại dịch vụ nền sau khi bật máy hoặc cập nhật app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        RefreshJob.schedule(c)
        if (Store.serviceEnabled(c)) UsageService.start(c)
        UsageWidget.updateAll(c)
    }
}
