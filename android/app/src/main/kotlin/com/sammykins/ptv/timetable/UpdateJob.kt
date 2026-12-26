package com.sammykins.ptv.timetable

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.planner.PlannerException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Looks for a newer timetable once a day, when the phone is on Wi-Fi. Android stops a job after 10 minutes, or when the
 * Wi-Fi goes, and the next one carries on from there.
 */
class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val timetables = (application as PtvApp).parts.timetables
        work =
            CoroutineScope(Dispatchers.Main).launch {
                val again =
                    try {
                        timetables.update()
                        false
                    } catch (_: IOException) {
                        true
                    } catch (_: PlannerException) {
                        false
                    }
                jobFinished(params, again)
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 1
        private const val BYTES = 110_000_000L

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(
                JobInfo
                    .Builder(ID, ComponentName(context, UpdateJob::class.java))
                    .setPeriodic(TimeUnit.DAYS.toMillis(1))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setEstimatedNetworkBytes(BYTES, 0)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
        }
    }
}
