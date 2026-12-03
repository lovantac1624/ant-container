package hieu9779.automate.feature.execution.executor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Tiny JSONPath-like resolver for macro HTTP response parsing.
 */
object SimpleJsonPath {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun extract(jsonString: String, path: String): String? {
        if (jsonString.isBlank() || path.isBlank()) return null
        val root = try { json.parseToJsonElement(jsonString) } catch (_: Throwable) { return null }
        val segments = parsePath(path) ?: return null
        var current: JsonElement = root
        for (seg in segments) {
            current = when (seg) {
                is Segment.Field -> (current as? JsonObject)?.get(seg.name) ?: return null
                is Segment.Index -> (current as? JsonArray)?.getOrNull(seg.idx) ?: return null
            }
        }
        return when (current) {
            is JsonNull -> null
            is JsonPrimitive -> {
                val content = current.content
                if (content.endsWith(".0")) content.dropLast(2) else content
            }
            else -> current.toString()
        }
    }

    private sealed class Segment {
        data class Field(val name: String) : Segment()
        data class Index(val idx: Int) : Segment()
    }

    private fun parsePath(path: String): List<Segment>? {
        if (path == "$") return emptyList()
        var i = if (path.startsWith("$")) 1 else 0
        val out = mutableListOf<Segment>()
        while (i < path.length) {
            when (path[i]) {
                '.' -> {
                    i++
                    val start = i
                    while (i < path.length && path[i] != '.' && path[i] != '[') i++
                    if (i == start) return null
                    out += Segment.Field(path.substring(start, i))
                }
                '[' -> {
                    val end = path.indexOf(']', i + 1)
                    if (end < 0) return null
                    val inner = path.substring(i + 1, end).trim()
                    val seg = when {
                        inner.startsWith("\"") && inner.endsWith("\"") && inner.length >= 2 ->
                            Segment.Field(inner.substring(1, inner.length - 1))
                        inner.startsWith("'") && inner.endsWith("'") && inner.length >= 2 ->
                            Segment.Field(inner.substring(1, inner.length - 1))
                        else -> {
                            val idx = inner.toIntOrNull() ?: return null
                            Segment.Index(idx)
                        }
                    }
                    out += seg
                    i = end + 1
                }
                else -> return null
            }
        }
        return out
    }
}
