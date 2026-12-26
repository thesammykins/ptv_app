package com.sammykins.ptv.search

import android.content.Context
import androidx.core.content.edit
import com.sammykins.ptv.planner.Place
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The places that the rider chose last, newest first. They outlive a timetable, because a stop has PTV's own ID. */
class Recents(
    context: Context,
) {
    private val saved = context.getSharedPreferences("recent", Context.MODE_PRIVATE)

    var places: List<Place> = read()
        private set

    fun add(place: Place) {
        places = (listOf(place) + places.filter { !it.isSame(place) }).take(MOST)
        saved.edit { putString("places", Json.encodeToString(places)) }
    }

    private fun read(): List<Place> =
        try {
            saved.getString("places", null)?.let { Json.decodeFromString<List<Place>>(it) }.orEmpty()
        } catch (_: SerializationException) {
            // Another version of the app wrote them.
            emptyList()
        }

    private companion object {
        const val MOST = 5
    }
}
