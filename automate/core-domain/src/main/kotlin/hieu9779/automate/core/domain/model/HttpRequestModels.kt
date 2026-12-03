package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

/**
 * HTTP method for [MacroAction.HttpRequest].
 */
@Serializable
enum class HttpMethod { GET, POST, PUT, PATCH, DELETE, HEAD }

/**
 * Body encoding for [MacroAction.HttpRequest].
 */
@Serializable
enum class HttpBodyType { NONE, TEXT, JSON, FORM_URL_ENCODED }

/**
 * One HTTP header. [isSensitive]=true is redacted in logs/analytics and
 * scrubbed when the macro is exported to the gallery.
 */
@Serializable
data class HttpHeader(
    val key: String,
    val value: String,
    val isSensitive: Boolean = false
)

/**
 * Where to extract the value from when applying a [HttpResponseParseRule].
 */
@Serializable
enum class ResponseSource {
    /** Whole raw body as a single string. [HttpResponseParseRule.expression] ignored. */
    BODY_RAW,
    /** Parse body as JSON and apply a JSONPath expression like `$.data.token`, `$.items[0].id`. */
    BODY_JSON,
    /** HTTP status code. [HttpResponseParseRule.expression] ignored. */
    STATUS,
    /** Response header value. [HttpResponseParseRule.expression] = header name (case-insensitive). */
    HEADER
}

/**
 * One extraction rule applied to the HTTP response. The extracted value is written into
 * [targetVariable] (an existing macro variable). Type conversion is best-effort: NUMBER target
 * tries to parse as double; STRING/DROPDOWN are written as-is. If extraction fails or value is
 * missing, [defaultValue] is used.
 */
@Serializable
data class HttpResponseParseRule(
    val source: ResponseSource = ResponseSource.BODY_JSON,
    val expression: String = "",
    val targetVariable: String = "",
    val defaultValue: String = ""
)
