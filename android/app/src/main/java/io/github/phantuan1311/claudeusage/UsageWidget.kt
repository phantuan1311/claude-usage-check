package io.github.phantuan1311.claudeusage

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class UsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(context, mgr, ids)
        // Lịch cập nhật định kỳ của hệ thống (~30 phút): lấy số mới nếu số đang có đã cũ.
        refreshAsync(context, 5 * 60_000L)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            UsageRepo.resetBackoff()
            refreshAsync(context, 3_000L)
        }
    }

    private fun refreshAsync(context: Context, minGapMs: Long) {
        val pending = goAsync()
        thread {
            try {
                UsageRepo.refresh(context, minGapMs)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "io.github.phantuan1311.claudeusage.WIDGET_REFRESH"

        fun updateAll(c: Context) {
            val mgr = AppWidgetManager.getInstance(c)
            val ids = mgr.getAppWidgetIds(ComponentName(c, UsageWidget::class.java))
            if (ids.isNotEmpty()) render(c, mgr, ids)
        }

        private fun render(c: Context, mgr: AppWidgetManager, ids: IntArray) {
            val views = build(c)
            ids.forEach { mgr.updateAppWidget(it, views) }
        }

        private fun levelColor(c: Context, p: Double?) = c.getColor(
            when (Fmt.level(p)) {
                3 -> R.color.bad
                2 -> R.color.warn
                1 -> R.color.ok
                else -> R.color.muted
            },
        )

        private fun build(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_usage)
            val acc = Store.active(c)
            val u = Usage.parse(acc?.usageJson)

            fun fill(pctId: Int, barId: Int, resetId: Int, w: Window?, emptyReset: String) {
                v.setTextViewText(pctId, Fmt.pct(w?.pct))
                v.setTextColor(pctId, levelColor(c, w?.pct))
                v.setProgressBar(barId, 100, (w?.pct ?: 0.0).roundToInt(), false)
                v.setTextViewText(resetId, if (w?.resetsAt == null) emptyReset else "Reset ${Fmt.resetShort(w.resetsAt)}")
            }
            fill(R.id.w_pct5, R.id.w_bar5, R.id.w_reset5, u?.fiveHour, "Chưa có phiên")
            fill(R.id.w_pct7, R.id.w_bar7, R.id.w_reset7, u?.sevenDay, "—")

            v.setTextViewText(
                R.id.w_updated,
                when {
                    acc == null -> "Chạm để đăng nhập"
                    acc.needsLogin -> "Cần đăng nhập lại"
                    acc.updatedAt > 0 -> "Cập nhật ${Fmt.timeShort(acc.updatedAt)}"
                    else -> "Chưa có dữ liệu"
                },
            )

            val open = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                c, 1, Intent(c, UsageWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.widget_root, open)
            v.setOnClickPendingIntent(R.id.w_refresh, refresh)
            return v
        }
    }
}
