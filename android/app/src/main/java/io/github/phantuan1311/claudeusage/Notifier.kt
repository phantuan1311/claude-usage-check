package io.github.phantuan1311.claudeusage

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlin.math.roundToInt

/** Thông báo cố định của dịch vụ nền, hiện % usage (cả trên màn hình khoá). */
object Notifier {
    const val CHANNEL = "usage"
    const val ID = 1

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "Mức sử dụng Claude", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Hiện % giới hạn 5 giờ và giới hạn tuần"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    fun build(c: Context): Notification {
        ensureChannel(c)
        val list = Store.accounts(c)
        val acc = Store.active(c)
        val u = Usage.parse(acc?.usageJson)

        val title: String
        val text: String
        if (acc == null) {
            title = "Chưa đăng nhập"
            text = "Mở app để đăng nhập tài khoản Claude"
        } else if (acc.needsLogin) {
            title = "Cần đăng nhập lại"
            text = acc.label(list.indexOfFirst { it.id == acc.id })
        } else {
            title = "5 giờ: ${Fmt.pct(u?.fiveHour?.pct)}  ·  Tuần: ${Fmt.pct(u?.sevenDay?.pct)}"
            val r5 = u?.fiveHour?.resetsAt?.let { "5h reset ${Fmt.resetShort(it)}" } ?: "Chưa có phiên 5 giờ"
            val r7 = u?.sevenDay?.resetsAt?.let { "tuần reset ${Fmt.resetShort(it)}" }
            text = listOfNotNull(r5, r7).joinToString("  ·  ")
        }

        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        if (acc != null && !acc.needsLogin) {
            b.setSubText(acc.label(list.indexOfFirst { it.id == acc.id }))
            u?.fiveHour?.pct?.let { b.setProgress(100, it.roundToInt(), false) }
        }
        return b.build()
    }

    fun update(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        try {
            nm.notify(ID, build(c))
        } catch (e: SecurityException) {
            // Chưa được cấp quyền thông báo
        }
    }

    fun cancel(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ID)
}
