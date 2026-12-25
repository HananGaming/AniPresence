package com.anipresence.sync

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Expected provider failure (HTTP status / GraphQL errors), with retry hint. */
class ProviderException(
    message: String,
    val code: Int = -1,
    val retryable: Boolean = false,
) : Exception(message)

/** Minimal blocking HTTP helper. Call from background threads only. */
object Http {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    data class Response(val code: Int, val body: String)

    fun execute(request: Request): Response {
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            return Response(resp.code, body)
        }
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): Response {
        val b = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> b.header(k, v) }
        return execute(b.build())
    }

    fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap()): Response {
        val b = Request.Builder().url(url)
            .post(json.toRequestBody(JSON))
        headers.forEach { (k, v) -> b.header(k, v) }
        return execute(b.build())
    }

    fun patchForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val b = Request.Builder().url(url).patch(fb.build())
        headers.forEach { (k, v) -> b.header(k, v) }
        return execute(b.build())
    }

    fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val b = Request.Builder().url(url).post(fb.build())
        headers.forEach { (k, v) -> b.header(k, v) }
        return execute(b.build())
    }

    /** Throw [ProviderException] for non-2xx, with sane retry classification. */
    fun require2xx(resp: Response, what: String): String {
        if (resp.code in 200..299) return resp.body
        val retryable = resp.code == 429 || resp.code in 500..599
        throw ProviderException("$what failed (HTTP ${resp.code})", resp.code, retryable)
    }

    /** Wrap transport errors so callers can treat them uniformly as retryable. */
    fun guardIo(what: String, block: () -> String): String = try {
        block()
    } catch (e: IOException) {
        throw ProviderException("$what network error: ${e.message}", -1, retryable = true)
    }
}
