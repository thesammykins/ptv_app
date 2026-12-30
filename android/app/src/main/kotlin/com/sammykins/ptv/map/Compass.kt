package com.sammykins.ptv.map

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.planner.Here
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Which way the phone faces, and what the rider has the map do about it. */
class Compass(
    context: Context,
) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val direction = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val magnet = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val kept = context.getSharedPreferences("compass", Context.MODE_PRIVATE)
    private val chosen = mutableStateMapOf(*Going.entries.map { it to kept.getBoolean(it.name, it == Going.OnFoot) }.toTypedArray())

    /** Whether this phone can tell which way it faces. */
    val works get() = direction != null

    /** Whether the map turns with the rider on this part of a trip. It does on walks until they say otherwise. */
    fun turns(going: Going) = works && chosen.getValue(going)

    /** Remembers it for the next trip as well. */
    fun choose(
        going: Going,
        turns: Boolean,
    ) {
        chosen[going] = turns
        kept.edit { putBoolean(going.name, turns) }
    }

    /**
     * Degrees clockwise from true north, each time that they change by one, or null while the phone isn't sure. [place]
     * is where it is, because the magnetic north that it finds is 8 to 13 degrees off in Victoria. [rotation] is the
     * screen's.
     */
    fun follow(
        place: Here,
        rotation: () -> Int,
    ): Flow<Float?> =
        callbackFlow {
            val off = GeomagneticField(place.lat.toFloat(), place.lon.toFloat(), 0f, System.currentTimeMillis()).declination
            val listener =
                object : SensorEventListener {
                    private val axes = FloatArray(9)
                    private var disturbed = false
                    private var last: Float? = null

                    override fun onAccuracyChanged(
                        sensor: Sensor,
                        accuracy: Int,
                    ) {
                        // Android calls the direction itself accurate whatever happens.
                        if (sensor == magnet) disturbed = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
                    }

                    override fun onSensorChanged(event: SensorEvent) {
                        if (event.sensor != direction) return
                        val error = event.values.getOrElse(4) { 0f }
                        SensorManager.getRotationMatrixFromVector(axes, event.values)
                        val way = if (disturbed || error > UNSURE) null else ahead(axes, rotation())?.let { shorter(it + off) }
                        val before = last
                        if (way == before || way != null && before != null && abs(shorter(way - before)) < 1) return
                        last = way
                        trySend(way)
                    }
                }
            sensors.registerListener(listener, direction, SensorManager.SENSOR_DELAY_GAME)
            if (magnet != null) sensors.registerListener(listener, magnet, SensorManager.SENSOR_DELAY_NORMAL)
            awaitClose { sensors.unregisterListener(listener) }
        }.conflate()

    private companion object {
        /** How far off the phone can think it is, in radians. An eighth of a turn is as good as another street. */
        const val UNSURE = (PI / 4).toFloat()
    }
}

/**
 * Where someone is looking who holds the phone up or flat: a flat one points with its top edge and an upright one with
 * its back, and both count in between. [axes] is where the phone's own point, as rows of east, north and up. Null when it
 * points at neither, such as over someone's head.
 */
internal fun ahead(
    axes: FloatArray,
    rotation: Int,
): Float? {
    val (x, y) =
        when (rotation) {
            Surface.ROTATION_90 -> 1f to 0f
            Surface.ROTATION_180 -> 0f to -1f
            Surface.ROTATION_270 -> -1f to 0f
            else -> 0f to 1f
        }
    val east = axes[0] * x + axes[1] * y - axes[2]
    val north = axes[3] * x + axes[4] * y - axes[5]
    return if (hypot(east, north) < 0.3f) null else (atan2(east, north) * 180 / PI).toFloat()
}

/** The [way] that the rider faces, as of when the phone was last [sure]. */
internal class Facing {
    var way by mutableFloatStateOf(0f)
    var sure by mutableStateOf(false)
}

/** Listens only while someone looks at a map that's [wanted] to turn. [place] is anywhere on it. */
@Composable
internal fun rememberFacing(
    compass: Compass,
    wanted: Boolean,
    place: Spot,
): Facing {
    val facing = remember { Facing() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    LaunchedEffect(compass, wanted) {
        facing.sure = false
        if (!wanted) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            compass.follow(place.here()) { view.display?.rotation ?: Surface.ROTATION_0 }.collect {
                if (it != null) facing.way = it
                facing.sure = it != null
            }
        }
    }
    return facing
}
