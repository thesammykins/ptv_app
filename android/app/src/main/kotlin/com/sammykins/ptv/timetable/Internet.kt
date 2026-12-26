package com.sammykins.ptv.timetable

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.net.URL
import java.net.URLConnection

/** A connection to the internet. Two that are equal are the same one. */
interface Link {
    /** Whether it costs nothing by the megabyte, as most Wi-Fi does and most mobile data doesn't. */
    val free: Boolean

    /** Goes over this connection or not at all, even once the phone has moved to another. */
    fun open(url: URL): URLConnection
}

interface Internet {
    /** The connection that apps have now, or null when there's none, and then each one that takes its place. */
    val link: Flow<Link?>
}

class PhoneInternet(
    context: Context,
) : Internet {
    private val phone = context.getSystemService(ConnectivityManager::class.java)

    override val link =
        callbackFlow<Link?> {
            val watch =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(
                        network: Network,
                        can: NetworkCapabilities,
                    ) {
                        trySend(PhoneLink(network, can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))
                    }

                    override fun onLost(network: Network) {
                        trySend(null)
                    }
                }
            // Android says nothing when there's no connection to begin with.
            if (phone.activeNetwork == null) trySend(null)
            phone.registerDefaultNetworkCallback(watch)
            awaitClose { phone.unregisterNetworkCallback(watch) }
        }.distinctUntilChanged()

    private data class PhoneLink(
        val network: Network,
        override val free: Boolean,
        /** Wi-Fi in a café reaches nothing until someone signs in, and is worth trying again once they have. */
        val works: Boolean,
    ) : Link {
        override fun open(url: URL): URLConnection = network.openConnection(url)
    }
}
