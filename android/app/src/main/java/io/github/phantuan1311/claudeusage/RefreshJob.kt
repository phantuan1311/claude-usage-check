package io.github.phantuan1311.claudeusage

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/** Dự phòng khi không bật dịch vụ nền: hệ thống cho chạy khoảng 15 phút một lần. */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            try {
                UsageRepo.refresh(applicationContext, 5 * 60_000L)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 1

        /** Không bao giờ được làm crash app: tác vụ này chỉ là dự phòng. */
        fun schedule(c: Context) {
            try {
                val js = c.getSystemService(JobScheduler::class.java)
                if (js.getPendingJob(JOB_ID) != null) return
                js.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(c, RefreshJob::class.java))
                        .setPeriodic(15 * 60_000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            } catch (e: Exception) {
                android.util.Log.w("ClaudeUsage", "Không đặt được tác vụ nền", e)
            }
        }
    }
}
