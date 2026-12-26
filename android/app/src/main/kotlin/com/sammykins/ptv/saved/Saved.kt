package com.sammykins.ptv.saved

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.ui.stopName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

enum class Label { Home, Work }

/** A place that the rider wants to get to in one tap. It goes by its own name without a [label]. */
@Serializable
data class SavedPlace(
    val label: Label?,
    val place: Place,
) {
    val name get() = label?.name ?: stopName(place.name)

    /** Its suburb, after its own name when that isn't already said. */
    val where get() = listOfNotNull(stopName(place.name).takeIf { label != null }, place.suburb.ifEmpty { null }).joinToString()
}

/** The rider's saved places: home, then work, then the others as they were saved. */
class Saved(
    context: Context,
) {
    private val kept = context.getSharedPreferences("saved", Context.MODE_PRIVATE)

    var places by mutableStateOf(read())
        private set

    fun find(place: Place): SavedPlace? = places.find { it.place.isSame(place) }

    /** What the rider calls it. */
    fun nameOf(place: Place): String = find(place)?.name ?: stopName(place.name)

    /** There's one home and one work, so this takes the place of the last one. */
    fun save(
        place: Place,
        label: Label?,
    ) = keep((places.filter { !it.place.isSame(place) && (label == null || it.label != label) } + SavedPlace(label, place)).sortedBy { it.label?.ordinal ?: Label.entries.size })

    fun remove(place: Place) = keep(places.filter { !it.place.isSame(place) })

    private fun keep(all: List<SavedPlace>) {
        places = all
        kept.edit { putString("places", Json.encodeToString(all)) }
    }

    private fun read(): List<SavedPlace> =
        try {
            kept.getString("places", null)?.let { Json.decodeFromString<List<SavedPlace>>(it) }.orEmpty()
        } catch (_: SerializationException) {
            // Another version of the app wrote them.
            emptyList()
        }
}
