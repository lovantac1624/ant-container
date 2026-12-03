package hieu9779.automate.feature.execution.executor

import hieu9779.automate.core.domain.executor.HttpClient
import hieu9779.automate.core.domain.executor.HttpExecRequest
import hieu9779.automate.core.domain.executor.HttpExecResponse
import hieu9779.automate.core.domain.model.HttpBodyType
import hieu9779.automate.core.domain.model.HttpMethod
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import timber.log.Timber
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * OkHttp-backed [HttpClient] used by the macro execution engine without requiring `:core-network`.
 */
class OkHttpMacroHttpClient(
    baseClient: OkHttpClient? = null
) : HttpClient {

    private val client: OkHttpClient = (baseClient ?: OkHttpClient.Builder().build())
        .newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun execute(request: HttpExecRequest): HttpExecResponse =
        withContext(Dispatchers.IO) { executeInternal(request) }

    private suspend fun executeInternal(req: HttpExecRequest): HttpExecResponse {
        val start = System.currentTimeMillis()
        val perCall = client.newBuilder()
            .callTimeout(req.timeoutMs, TimeUnit.MILLISECONDS)
            .build()

        val builder = Request.Builder().url(req.url)
        req.headers.forEach { h ->
            if (h.key.isNotBlank()) builder.addHeader(h.key, h.value)
        }
        val body = buildBody(req)
        builder.method(req.method.name, body)

        Timber.i("HTTP -> ${req.method} ${redactUrl(req.url)} timeout=${req.timeoutMs}ms")

        return try {
            val call = perCall.newCall(builder.build())
            val response = call.await()
            response.use { r ->
                val rawBytes = r.body?.bytes() ?: ByteArray(0)
                val truncated = rawBytes.size > MAX_BODY_BYTES
                val bodyStr = if (truncated) {
                    String(rawBytes.copyOf(MAX_BODY_BYTES))
                } else {
                    String(rawBytes)
                }
                val headers = r.headers.toMultimap().mapValues { it.value.firstOrNull() ?: "" }
                val durationMs = System.currentTimeMillis() - start

                HttpExecResponse(
                    statusCode = r.code,
                    body = bodyStr,
                    headers = headers,
                    durationMs = durationMs,
                    errorMessage = null,
                    bodyTruncated = truncated
                )
            }
        } catch (e: IOException) {
            Timber.w(e, "HTTP network error: ${req.method} ${redactUrl(req.url)}")
            HttpExecResponse(
                statusCode = 0,
                body = "",
                headers = emptyMap(),
                durationMs = System.currentTimeMillis() - start,
                errorMessage = e.message ?: "Network error"
            )
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "HTTP invalid URL: ${req.url}")
            HttpExecResponse(
                statusCode = 0,
                body = "",
                headers = emptyMap(),
                durationMs = System.currentTimeMillis() - start,
                errorMessage = "Invalid URL: ${e.message}"
            )
        }
    }

    private fun buildBody(req: HttpExecRequest): RequestBody? {
        if (req.method == HttpMethod.GET || req.method == HttpMethod.HEAD) return null
        return when (req.bodyType) {
            HttpBodyType.NONE -> ByteArray(0).toRequestBody(null)
            HttpBodyType.TEXT -> req.body.toRequestBody("text/plain; charset=utf-8".toMediaTypeOrNull())
            HttpBodyType.JSON -> req.body.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            HttpBodyType.FORM_URL_ENCODED -> {
                val encoded = if (req.body.contains('\n')) {
                    req.body.lineSequence()
                        .filter { it.isNotBlank() }
                        .map { line ->
                            val idx = line.indexOf('=')
                            if (idx <= 0) URLEncoder.encode(line, "UTF-8")
                            else URLEncoder.encode(line.substring(0, idx), "UTF-8") + "=" +
                                URLEncoder.encode(line.substring(idx + 1), "UTF-8")
                        }
                        .joinToString("&")
                } else req.body
                encoded.toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull())
            }
        }
    }

    private fun redactUrl(url: String): String {
        val q = url.indexOf('?')
        return if (q < 0) url else url.substring(0, q) + "?<redacted>"
    }

    companion object {
        const val MAX_BODY_BYTES = 5 * 1024 * 1024
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont: CancellableContinuation<Response> ->
    cont.invokeOnCancellation {
        try { cancel() } catch (_: Throwable) {}
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWith(Result.failure(e))
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response)
        }
    })
}
