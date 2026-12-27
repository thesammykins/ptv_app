package com.sammykins.ptv.search

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import com.sammykins.ptv.planner.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

/** Finds addresses, which the timetable doesn't have. */
interface Addresses {
    /** The likeliest first, or null when nothing can look them up now. */
    suspend fun find(text: String): List<Place>?
}

/** Asks the phone's own address search, which sends what the rider types to whoever makes it. On most phones that is Google. */
class PhoneAddresses(
    context: Context,
) : Addresses {
    private val geocoder = if (Geocoder.isPresent()) Geocoder(context, Locale.ENGLISH) else null

    override suspend fun find(text: String): List<Place>? {
        val found = if (geocoder == null) null else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) geocoder.ask(text) else geocoder.askAndWait(text)
        return found?.filter { it.isInVictoria() }?.mapNotNull { it.place() }?.distinctBy { it.name to it.suburb }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun Geocoder.ask(text: String): List<Address>? =
        suspendCancellableCoroutine { answer ->
            val listener =
                object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: List<Address>) = answer.resume(addresses)

                    override fun onError(errorMessage: String?) = answer.resume(null)
                }
            getFromLocationName(text, MOST, SOUTH, WEST, NORTH, EAST, listener)
        }

    @Suppress("DEPRECATION") // Android 12 has no other.
    private suspend fun Geocoder.askAndWait(text: String): List<Address>? =
        withContext(Dispatchers.IO) {
            try {
                getFromLocationName(text, MOST, SOUTH, WEST, NORTH, EAST).orEmpty()
            } catch (_: IOException) {
                null
            }
        }

    /** The limits in the question only make places inside them likelier. */
    private fun Address.isInVictoria() = hasLatitude() && hasLongitude() && latitude in SOUTH..NORTH && longitude in WEST..EAST

    private companion object {
        const val MOST = 5

        // Victoria, and the towns across the river that its trains and coaches go to.
        const val SOUTH = -39.2
        const val NORTH = -33.9
        const val WEST = 140.9
        const val EAST = 150.1
    }
}

/** Such as `120 Gold Street` in `Clifton Hill`, or `Melbourne Cricket Ground` in `East Melbourne`. Null for one without a name. */
internal fun Address.place(): Place? {
    val street = listOfNotNull(subThoroughfare, thoroughfare).joinToString(" ").takeIf { thoroughfare != null }
    // For a plain address the feature is only its number, its street or its postcode.
    val own = featureName?.takeIf { name -> name.none(Char::isDigit) && name != thoroughfare }
    val suburb = locality ?: subLocality ?: subAdminArea
    val name = own ?: street ?: suburb ?: return null
    return Place("", name, suburb?.takeIf { it != name }.orEmpty(), railway = false, latitude, longitude)
}
