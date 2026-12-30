package com.sammykins.ptv.map

import android.graphics.Path

/**
 * What one square has on it, read from a Mapbox Vector Tile in OpenMapTiles' layers. Everything is measured from the
 * square's top left, and its side is 1. Throws [IndexOutOfBoundsException] when the bytes are damaged.
 */
class Town(
    bytes: ByteArray,
    private val forWalking: Boolean = false,
    /** Whether it's for a map so close that the footpaths and buildings show. */
    private val close: Boolean = false,
) {
    val parks = Path()
    val water = Path()
    val streets = Path()
    val roads = Path()
    val mainRoads = Path()
    val footpaths = Path()
    val buildings = Path()
    val names = mutableListOf<Name>()
    val ways = mutableListOf<Name>()

    /** The [text] of a street and where it runs, as pairs of across and down. */
    class Name(
        val text: String,
        val along: FloatArray,
        val ground: Boolean = true,
        val street: Boolean = false,
    )

    init {
        val tile = Bytes(bytes, 0, bytes.size)
        while (tile.more()) if (tile.field() == 3) read(tile.inside()) else tile.skip()
    }

    private fun read(layer: Bytes) {
        var name = ""
        var side = 4096f
        val keys = mutableListOf<String>()
        val values = mutableListOf<String>()
        val features = mutableListOf<Bytes>()
        while (layer.more()) {
            when (layer.field()) {
                1 -> name = layer.text()
                2 -> features += layer.inside()
                3 -> keys += layer.text()
                4 -> values += value(layer.inside())
                5 -> side = layer.number().toFloat()
                else -> layer.skip()
            }
        }
        if (name !in LAYERS || side <= 0 || forWalking && name in FILLED || name == "building" && !close) return
        for (feature in features) {
            var about = emptyMap<String, String>()
            var shape: Bytes? = null
            var type = 0
            while (feature.more()) {
                when (feature.field()) {
                    2 -> about = feature.inside().let { tags -> buildMap { while (tags.more()) put(keys[tags.number()], values[tags.number()]) } }
                    3 -> type = feature.number()
                    4 -> shape = feature.inside()
                    else -> feature.skip()
                }
            }
            if (!forWalking) {
                add(name, about, shape ?: continue, side)
            } else if (type == 2 && name == "transportation" && walkable(about)) {
                val text = if (about["subclass"] == "steps") "the steps" else ""
                val ground = "layer" !in about && "brunnel" !in about && "level" !in about
                shape?.lines(side) { ways += Name(text, it, ground) }
            } else if (type == 2 && name == "transportation_name") {
                val text = about["name"] ?: continue
                val street = about["class"] in NAMED || about["class"] == "service"
                shape?.lines(side) { names += Name(text, it, street = street) }
            }
        }
    }

    private fun walkable(tags: Map<String, String>): Boolean {
        if (tags["access"] != null || "indoor" in tags || "expressway" in tags || "ramp" in tags) return false
        val allowed = tags["foot"] in setOf("yes", "designated", "permissive")
        if ("foot" in tags && !allowed) return false
        return when (tags["class"]) {
            "minor", "tertiary", "secondary", "primary" -> true
            "trunk" -> allowed
            "service" -> tags["service"] == "alley" || allowed
            "path" -> allowed || tags["subclass"] in setOf("footway", "path", "steps", "pedestrian")
            else -> false
        }
    }

    private fun add(
        layer: String,
        about: Map<String, String>,
        shape: Bytes,
        side: Float,
    ) {
        val kind = about["class"]
        val into =
            when (layer) {
                "water" -> water
                "park" -> parks
                "building" -> buildings
                "landcover" -> parks.takeIf { kind == "grass" || kind == "wood" }
                "landuse" -> parks.takeIf { kind == "cemetery" || kind == "pitch" }
                "transportation" ->
                    when (kind) {
                        "motorway", "trunk", "primary", "secondary" -> mainRoads
                        "tertiary" -> roads
                        "minor" -> streets
                        "path" -> footpaths.takeIf { close }
                        else -> null
                    }
                else -> {
                    val text = about["name"]
                    if (text != null && kind in NAMED) shape.lines(side) { names += Name(text, it) }
                    null
                }
            } ?: return
        val filled = layer in FILLED
        shape.lines(side) { line ->
            into.moveTo(line[0], line[1])
            for (i in 2 until line.size step 2) into.lineTo(line[i], line[i + 1])
            if (filled) into.close()
        }
    }

    /** Text, or nothing for a number, because only text says what something is. */
    private fun value(from: Bytes): String {
        var text = ""
        while (from.more()) if (from.field() == 1) text = from.text() else from.skip()
        return text
    }

    private companion object {
        val FILLED = setOf("water", "park", "landcover", "landuse", "building")
        val LAYERS = FILLED + "transportation" + "transportation_name"
        val NAMED = setOf("trunk", "primary", "secondary", "tertiary", "minor")
    }
}

/** Part of a protobuf message. */
private class Bytes(
    private val all: ByteArray,
    private var at: Int,
    private val end: Int,
) {
    private var wire = 0

    fun more() = at < end

    /** The number of the next field. */
    fun field(): Int = number().let { wire = it and 7; it ushr 3 }

    fun number(): Int {
        var n = 0
        var shift = 0
        while (true) {
            val b = all[at++].toInt()
            if (shift < 32) n = n or ((b and 127) shl shift)
            if (b >= 0) return n
            shift += 7
        }
    }

    fun inside(): Bytes {
        val length = number()
        if (length < 0 || length > end - at) throw IndexOutOfBoundsException("a square of the map stops early")
        return Bytes(all, at, at + length).also { at += length }
    }

    fun text(): String = inside().let { String(all, it.at, it.end - it.at) }

    fun skip() {
        when (wire) {
            0 -> number()
            1 -> at += 8
            2 -> inside()
            else -> at += 4
        }
    }

    /** Each line of a shape, or each edge of an area. Steps are from the place before, whichever line that's on. */
    fun lines(
        side: Float,
        each: (FloatArray) -> Unit,
    ) {
        var x = 0
        var y = 0
        var line = FloatArray(16)
        var size = 0
        val done = {
            if (size >= 4) each(line.copyOf(size))
            size = 0
        }
        while (more()) {
            val command = number()
            when (command and 7) {
                1, 2 ->
                    repeat(command ushr 3) {
                        if (command and 7 == 1) done()
                        x += step()
                        y += step()
                        if (size == line.size) line = line.copyOf(size * 2)
                        line[size++] = x / side
                        line[size++] = y / side
                    }
                else -> done()
            }
        }
        done()
    }

    private fun step(): Int = number().let { (it ushr 1) xor -(it and 1) }
}
