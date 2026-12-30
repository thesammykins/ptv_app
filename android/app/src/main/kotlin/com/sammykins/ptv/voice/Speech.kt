package com.sammykins.ptv.voice

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/** How much the app says out loud. Each one says what those before it do, and more. */
enum class Detail(
    val label: String,
) {
    Nothing("Nothing"),
    GetOff("When to get off"),
    Steps("Each step"),
    Turns("Every turn"),
}

/** What the rider wants to hear, on every trip or on one of them. */
@Serializable
data class Speech(
    /** What they last chose, which comes back when they hold the speaker again. */
    private val chosen: Detail = Detail.GetOff,
    val headphonesOnly: Boolean = true,
    /** Whether they held the speaker to stop it, which lasts for one trip. */
    @Transient private val muted: Boolean = false,
) {
    val detail get() = if (muted) Detail.Nothing else chosen

    fun isHeard(headphones: Boolean) = detail != Detail.Nothing && (headphones || !headphonesOnly)

    fun saying(detail: Detail) = copy(chosen = detail, muted = false)

    /** Stops it, or has it talk when it was silent, also when that's only because there are no headphones. */
    fun held(
        usual: Speech,
        headphones: Boolean,
    ): Speech {
        if (isHeard(headphones)) return copy(muted = true)
        return Speech(listOf(chosen, usual.chosen, Detail.GetOff).first { it != Detail.Nothing }, headphonesOnly && headphones)
    }
}

/** What the rider wants to hear on every trip. */
class SpeechChoice(
    context: Context,
) {
    private val kept = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val answer = MutableStateFlow(read())

    /** Null until they have said, and then the app asks on their first trip. */
    val said: StateFlow<Speech?> = answer.asStateFlow()

    fun choose(speech: Speech) {
        answer.value = speech
        kept.edit { putString("usual", Json.encodeToString(speech)) }
    }

    private fun read(): Speech? =
        try {
            kept.getString("usual", null)?.let { Json.decodeFromString<Speech>(it) }
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }
}
