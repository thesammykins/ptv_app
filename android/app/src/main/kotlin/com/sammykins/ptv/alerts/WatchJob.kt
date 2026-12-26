package com.sammykins.ptv.alerts

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.text.format.DateFormat
import androidx.core.app.NotificationManagerCompat
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.dayOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Looks after the lines that the rider follows. One job asks PTV about trouble every 15 minutes while they travel, and at
 * no other time. The other looks in the timetable at 6 pm for works that touch the next day. Each job runs once and sets
 * the next one.
 */
class WatchJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val parts = (application as PtvApp).parts
        work =
            CoroutineScope(Dispatchers.Main).launch {
                val alerts = if (params.jobId == TROUBLE) parts.watcher.trouble() else parts.watcher.works(Clock(DateFormat.is24HourFormat(this@WatchJob)))
                for (alert in alerts) {
                    alert.show(this@WatchJob)
                    parts.follows.hear(alert.ids)
                }
                if (params.jobId == TROUBLE) parts.push.tell()
                jobFinished(params, false)
                set(this@WatchJob, params.jobId, parts.follows, parts.now())
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val TROUBLE = 3
        private const val WORKS = 4

        private const val EVERY = 900L

        /** Sets the jobs that are missing, or both again once what they look for has [changed]. */
        fun schedule(
            context: Context,
            follows: Follows,
            now: Long,
            changed: Boolean,
        ) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            for (id in listOf(TROUBLE, WORKS)) if (changed || jobs.getPendingJob(id) == null) set(context, id, follows, now, changed)
        }

        /** Sets a job for the next time that there could be something to find, or for [soon]. */
        private fun set(
            context: Context,
            id: Int,
            follows: Follows,
            now: Long,
            soon: Boolean = false,
        ) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val at = if (NotificationManagerCompat.from(context).areNotificationsEnabled()) next(id, follows, now, soon) else null
            if (at == null) return jobs.cancel(id)
            val job =
                JobInfo
                    .Builder(id, ComponentName(context, WatchJob::class.java))
                    .setMinimumLatency(TimeUnit.SECONDS.toMillis(at - now))
                    .setPersisted(true)
            // The timetable is on the phone, and PTV's notices aren't.
            if (id == TROUBLE) job.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            jobs.schedule(job.build())
        }

        private fun next(
            id: Int,
            follows: Follows,
            now: Long,
            soon: Boolean,
        ): Long? {
            val times = follows.travel.next(now) ?: return null
            if (id == WORKS) {
                if (follows.lines.none { it.line.kind == Kind.Train }) return null
                if (soon) return now
                val today = Watcher.evening(dayOf(now))
                return if (today > now) today else Watcher.evening(dayOf(now).plusDays(1))
            }
            if (follows.lines.isEmpty()) return null
            if (now !in times) return times.first
            if (soon) return now
            return if (now + EVERY in times) now + EVERY else follows.travel.next(times.last + 1)?.first
        }
    }
}
