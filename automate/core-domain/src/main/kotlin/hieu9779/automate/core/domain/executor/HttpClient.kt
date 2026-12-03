package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.HttpBodyType
import hieu9779.automate.core.domain.model.HttpHeader
import hieu9779.automate.core.domain.model.HttpMethod

/**
 * Domain-level HTTP client used by the macro execution engine. Implementation lives in
 * `:core-network`. The interface is intentionally small and stateless so it can be mocked
 * in unit tests without Android dependencies.
 */
interface HttpClient {
    /**
     * Execute one HTTP call and return the response. Network/timeout errors are returned as
     * [HttpExecResponse] with `statusCode = 0` and a non-null [HttpExecResponse.errorMessage]
     * — they never throw.
     *
     * The call MUST be cancellable: cancelling the calling coroutine cancels the underlying
     * HTTP call.
     */
    suspend fun execute(request: HttpExecRequest): HttpExecResponse
}

/**
 * Resolved request (variable interpolation already done) that is handed to [HttpClient].
 */
data class HttpExecRequest(
    val url: String,
    val method: HttpMethod,
    val headers: List<HttpHeader>,
    val bodyType: HttpBodyType,
    val body: String,
    val timeoutMs: Long
)

/**
 * Response surfaced back to the executor. [body] is truncated to a max size by the
 * implementation (default 5 MB) — [bodyTruncated] indicates if truncation occurred.
 */
data class HttpExecResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String>,
    val durationMs: Long,
    val errorMessage: String? = null,
    val bodyTruncated: Boolean = false
) {
    val isSuccess: Boolean get() = errorMessage == null && statusCode in 200..299
}
