package com.anipresence.data.net

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Raw HTTP outcome before provider-specific mapping. */
sealed interface HttpResponse {
    data class Success(
        val code: Int,
        val body: JsonElement,
        val retryAfterSeconds: Long?,
    ) : HttpResponse

    data class HttpError(
        val code: Int,
        val body: String,
        val retryAfterSeconds: Long?,
    ) : HttpResponse

    data object NetworkError : HttpResponse
}

/**
 * Minimal JSON-over-HTTP client built on the platform's [HttpURLConnection].
 *
 * Deliberately dependency-free: tokens are passed as headers by callers and
 * are never logged. Bodies are capped to protect memory.
 */
class HttpJsonClient(
    private val userAgent: String = "AniPresence/0.2 (Android)",
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse = withContext(dispatcher) {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) ->
                connection.setRequestProperty(name, value)
            }
            if (body != null) {
                contentType?.let { connection.setRequestProperty("Content-Type", it) }
                connection.doOutput = true
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }
            }

            val code = connection.responseCode
            val retryAfter = connection.getHeaderField("Retry-After")
                ?.trim()
                ?.toLongOrNull()
            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val text = stream?.use { readLimited(it) } ?: ""
            if (code in 200..299) {
                val parsed = try {
                    JsonParser.parseString(text)
                } catch (_: Exception) {
                    return@withContext HttpResponse.HttpError(code, text, retryAfter)
                }
                HttpResponse.Success(code, parsed, retryAfter)
            } else {
                HttpResponse.HttpError(code, text, retryAfter)
            }
        } catch (_: IOException) {
            HttpResponse.NetworkError
        } catch (_: IllegalArgumentException) {
            // Invalid URL or unsupported method: a programming error, not a
            // transient network failure.
            HttpResponse.NetworkError
        } finally {
            connection?.disconnect()
        }
    }

    private fun readLimited(stream: java.io.InputStream): String {
        val buffer = ByteArray(8 * 1024)
        val output = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_BODY_BYTES) break
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_BODY_BYTES = 4 * 1024 * 1024
    }
}
