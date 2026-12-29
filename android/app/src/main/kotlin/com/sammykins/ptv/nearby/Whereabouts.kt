package com.sammykins.ptv.nearby

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.annotation.RequiresPermission
import com.sammykins.ptv.planner.Here
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Where the rider is. */
interface Whereabouts {
    val allowed: Boolean

    /** Null when the phone can't tell. */
    suspend fun find(): Here?

    /** Where the phone last was, as far as it knows without looking, or null when nobody has looked for a while. */
    fun last(): Here?
}

class PhoneWhereabouts(
    private val context: Context,
) : Whereabouts {
    private val locations = context.getSystemService(LocationManager::class.java)

    override val allowed get() = PERMISSIONS.any { context.checkSelfPermission(it) == PERMISSION_GRANTED }

    @SuppressLint("MissingPermission") // `allowed` checks it.
    override suspend fun find(): Here? {
        if (!allowed) return null
        val source = SOURCES.firstOrNull { locations.isProviderEnabled(it) } ?: return null
        val last = latest()
        if (last != null && last.age() < FRESH) return last.here()
        val now =
            withTimeoutOrNull(PATIENCE) {
                suspendCancellableCoroutine<Location?> { found ->
                    val stop = CancellationSignal()
                    found.invokeOnCancellation { stop.cancel() }
                    locations.getCurrentLocation(source, stop, context.mainExecutor) { if (found.isActive) found.resume(it) }
                }
            }
        return (now ?: last?.takeIf { it.age() < STALE })?.here()
    }

    @SuppressLint("MissingPermission")
    override fun last(): Here? = if (allowed) latest()?.takeIf { it.age() < STALE }?.here() else null

    @RequiresPermission(anyOf = [ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION])
    private fun latest() = SOURCES.mapNotNull { locations.getLastKnownLocation(it) }.minByOrNull { it.age() }

    private fun Location.age() = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000

    private fun Location.here() = Here(latitude, longitude)

    companion object {
        val PERMISSIONS = arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)

        private val SOURCES = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        private const val FRESH = 20_000L
        private const val STALE = 600_000L
        private const val PATIENCE = 8_000L
    }
}
