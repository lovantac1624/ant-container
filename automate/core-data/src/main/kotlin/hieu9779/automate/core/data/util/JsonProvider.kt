package hieu9779.automate.core.data.util

import kotlinx.serialization.json.Json

/**
 * Shared Json instance for serialization/deserialization across the data module.
 * Prevents creating multiple Json instances with same configuration.
 */
object JsonProvider {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}
