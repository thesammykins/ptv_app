package com.sammykins.ptv.alerts

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A line that the rider follows, and where they were when they first did. */
@Serializable
data class FollowedLine(
    val line: Line,
    val spot: Here,
)

/** The line that a rider means when they follow this one, which can be the buses that stand in for its trains. */
val Line.own get() = if (replaces) copy(id = trains, kind = Kind.Train, replaces = false) else this

/** The lines that the rider follows, when they travel, and what they have heard about. [onChange] runs after they change either of the first two. */
class Follows(
    context: Context,
    private val onChange: (Follows) -> Unit,
) {
    private val kept = context.getSharedPreferences("follows", Context.MODE_PRIVATE)

    var lines by mutableStateOf(read<List<FollowedLine>>("lines").orEmpty())
        private set

    /** Null until they have said, and the usual times count until then. */
    var said by mutableStateOf(read<Travel>("travel"))
        private set

    val travel get() = said ?: Travel()

    /** Newest last. */
    private var heard = read<List<String>>("heard").orEmpty()

    fun has(line: Line): Boolean = lines.any { it.line.id == line.own.id }

    /** [seen] are the notices that are on the screen already. */
    fun follow(
        line: Line,
        spot: Here,
        seen: List<String>,
    ) {
        hear(seen)
        keep((lines.filter { it.line.id != line.own.id } + FollowedLine(line.own, spot)).sortedWith(compareBy({ it.line.kind }, { it.line.name.toIntOrNull() ?: 0 }, { it.line.name })))
    }

    fun unfollow(line: Line) = keep(lines.filter { it.line.id != line.own.id })

    private fun keep(all: List<FollowedLine>) {
        lines = all
        kept.edit { putString("lines", Json.encodeToString(all)) }
        onChange(this)
    }

    fun travel(at: Travel) {
        said = at
        kept.edit { putString("travel", Json.encodeToString(at)) }
        onChange(this)
    }

    fun isNew(id: String): Boolean = id !in heard

    /** The rider knows about these now. */
    fun hear(ids: List<String>) {
        if (ids.all { it in heard }) return
        heard = (heard - ids.toSet() + ids).takeLast(MOST)
        kept.edit { putString("heard", Json.encodeToString(heard)) }
    }

    private inline fun <reified T> read(name: String): T? =
        try {
            kept.getString(name, null)?.let { Json.decodeFromString<T>(it) }
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }

    private companion object {
        /** PTV has about 260 notices at once in all of Victoria. */
        const val MOST = 300
    }
}
