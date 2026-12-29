package com.assinafy.sdk.http

import com.assinafy.sdk.SdkConstants
import com.assinafy.sdk.exceptions.ApiException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.ConnectionSpec
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.TlsVersion
import okio.BufferedSink
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Default cancellable [ApiHttpClient] backed by OkHttp.
 *
 * Authentication headers are attached only to requests that match the configured base URL's
 * scheme, host, and port, so redirects to another origin cannot receive credentials. HTTP 429 is
 * retried at most twice for read-only methods, honoring bounded server delay headers; mutation
 * requests disable redirects and automatic retries and are never retransmitted.
 * HTTPS negotiates TLS 1.2 or 1.3 only.
 *
 */
class OkHttpApiClient private constructor(
    internal val client: OkHttpClient,
    baseUrl: String,
) : ApiHttpClient {

    private val baseUrl = parseBaseUrl(baseUrl)
    private val mutationClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    /**
     * Creates the default transport.
     *
     * @param baseUrl Full absolute API prefix, including `/v1` on Assinafy-hosted URLs. A trailing
     * slash is accepted; user info, query, and fragment components are rejected.
     * @param apiKey Optional API key; mutually exclusive with [token].
     * @param token Optional Bearer token.
     * @param timeoutMs Positive connect, read, and write timeout in milliseconds.
     * @throws IllegalArgumentException for ambiguous credentials, an invalid URL or timeout, or
     * non-loopback HTTP.
     */
    constructor(
        baseUrl: String,
        apiKey: String?,
        token: String?,
        timeoutMs: Long = SdkConstants.DEFAULT_TIMEOUT_MS,
    ) : this(baseUrl, apiKey, token, timeoutMs, null)

    internal constructor(
        baseUrl: String,
        apiKey: String?,
        token: String?,
        timeoutMs: Long,
        language: String?,
    ) : this(
        client = buildClient(baseUrl, apiKey, token, timeoutMs, language),
        baseUrl = baseUrl,
    )

    internal constructor(client: OkHttpClient, baseUrl: String, @Suppress("UNUSED_PARAMETER") unused: Unit) :
        this(client, baseUrl)

    override suspend fun get(path: String, queryParams: Map<String, Any?>): HttpRawResponse =
        execute(Request.Builder().url(url(path, queryParams)).get().build())

    override suspend fun post(path: String, jsonBody: String?): HttpRawResponse {
        val body = jsonBody?.toRequestBody(JSON) ?: EMPTY_BODY
        return execute(Request.Builder().url(url(path)).post(body).build())
    }

    override suspend fun postIdempotent(path: String, jsonBody: String, idempotencyKey: String?): HttpRawResponse {
        val request = Request.Builder().url(url(path)).post(jsonBody.toRequestBody(JSON))
        idempotencyKey?.let { request.header("Idempotency-Key", it) }
        return execute(request.build())
    }

    override suspend fun postForm(path: String, fields: Map<String, String>): HttpRawResponse {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        return execute(Request.Builder().url(url(path)).post(form).build())
    }

    override suspend fun postMultipart(
        path: String,
        fileName: String,
        fileData: ByteArray,
        name: String,
        metadata: String?,
    ): HttpRawResponse {
        val form = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, fileData.toRequestBody(PDF))
            .addFormDataPart("name", name)
            .also { if (metadata != null) it.addFormDataPart("metadata", metadata) }
            .build()
        return execute(Request.Builder().url(url(path)).post(form).build())
    }

    override suspend fun postMultipartFile(
        path: String,
        fieldName: String,
        fileName: String,
        fileData: ByteArray,
        contentType: String,
    ): HttpRawResponse = uploadFile(path, fieldName, fileName, fileData, contentType, null)

    override suspend fun postTeamDocument(
        path: String,
        fileName: String,
        fileData: ByteArray,
        contentType: String,
        teamId: String,
    ): HttpRawResponse = uploadFile(path, "file", fileName, fileData, contentType, teamId)

    override suspend fun postDocumentIdempotent(
        path: String,
        fileName: String,
        fileData: ByteArray,
        contentType: String,
        teamId: String?,
        idempotencyKey: String,
    ): HttpRawResponse = uploadFile(path, "file", fileName, fileData, contentType, teamId, idempotencyKey)

    private suspend fun uploadFile(
        path: String,
        fieldName: String,
        fileName: String,
        fileData: ByteArray,
        contentType: String,
        teamId: String?,
        idempotencyKey: String? = null,
    ): HttpRawResponse {
        val form = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(fieldName, fileName, fileData.toRequestBody(contentType.toMediaType()))
            .also { if (teamId != null) it.addFormDataPart("team_id", teamId) }
            .build()
        val request = Request.Builder().url(url(path)).post(form)
        idempotencyKey?.let { request.header("Idempotency-Key", it) }
        return execute(request.build())
    }

    override suspend fun put(path: String, jsonBody: String?): HttpRawResponse {
        val body = jsonBody?.toRequestBody(JSON) ?: EMPTY_BODY
        return execute(Request.Builder().url(url(path)).put(body).build())
    }

    override suspend fun patch(path: String, jsonBody: String?): HttpRawResponse {
        val body = jsonBody?.toRequestBody(JSON) ?: EMPTY_BODY
        return execute(Request.Builder().url(url(path)).patch(body).build())
    }

    override suspend fun delete(path: String, jsonBody: String?): HttpRawResponse {
        val request = Request.Builder().url(url(path))
        if (jsonBody == null) request.delete() else request.delete(jsonBody.toRequestBody(JSON))
        return execute(request.build())
    }

    override suspend fun getBinary(path: String): ByteArray {
        val raw = executeWithRateLimitRetry(
            Request.Builder().url(url(path)).header("Accept", "*/*").get().build(),
        )
        val body = raw.body ?: ByteArray(0)
        if (raw.statusCode !in 200..299) {
            val errorBody = body.toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
            throw ApiException.fromResponse(raw.statusCode, errorBody, raw.headers)
        }
        if (raw.headers["content-type"]?.substringBefore(';')?.trim()?.equals("text/html", ignoreCase = true) == true) {
            throw ApiException("Expected a binary artifact but received an HTML page; the download link may have expired", raw.statusCode)
        }
        if (body.isEmpty()) throw ApiException("Empty binary response", raw.statusCode)
        return body
    }

    override suspend fun postSignature(path: String, imageData: ByteArray, contentType: String): HttpRawResponse {
        val body = imageData.toRequestBody(contentType.toMediaType())
        return execute(Request.Builder().url(url(path)).post(body).build())
    }

    override suspend fun getAbsolute(url: String): HttpRawResponse {
        val parsed = requireNotNull(url.trim().toHttpUrlOrNull()) { "Discovery URL must be an absolute HTTP(S) URL" }
        require(parsed.isHttps || parsed.host in LOOPBACK_HOSTS) { "Non-loopback discovery URLs require HTTPS" }
        require(parsed.username.isEmpty() && parsed.password.isEmpty() && parsed.fragment == null) {
            "Discovery URL must not contain user info or a fragment"
        }
        return execute(Request.Builder().url(parsed).get().build())
    }

    private fun url(path: String, queryParams: Map<String, Any?> = emptyMap()): HttpUrl {
        val resolved = requireNotNull(baseUrl.resolve(path.removePrefix("/"))) {
            "Path must be relative to the configured API root"
        }
        require(
            resolved.scheme == baseUrl.scheme &&
                resolved.host == baseUrl.host &&
                resolved.port == baseUrl.port &&
                resolved.encodedPath.startsWith(baseUrl.encodedPath),
        ) { "Path must stay inside the configured API root" }
        val builder = resolved.newBuilder()
        queryParams.forEach { (name, value) ->
            if (value != null) builder.addQueryParameter(name, value.toString())
        }
        return builder.build()
    }

    private suspend fun execute(request: Request): HttpRawResponse {
        val raw = executeWithRateLimitRetry(request)
        return HttpRawResponse(raw.statusCode, raw.body?.toString(Charsets.UTF_8), raw.headers)
    }

    private suspend fun executeWithRateLimitRetry(request: Request): RawHttpResponse {
        var attempt = 0
        while (true) {
            val response = executeOnce(request)
            if (response.statusCode != 429 || request.method !in RETRYABLE_METHODS || attempt >= MAX_RETRIES) {
                return response
            }
            attempt++
            delay(retryDelayMs(response.headers, attempt))
        }
    }

    private suspend fun executeOnce(request: Request): RawHttpResponse = suspendCancellableCoroutine { continuation ->
        val transport = if (request.method in RETRYABLE_METHODS) client else mutationClient
        val outgoing = if (request.method in RETRYABLE_METHODS || request.body?.isOneShot() == true) {
            request
        } else {
            val body = request.body ?: EMPTY_BODY
            request.newBuilder().method(
                request.method,
                object : RequestBody() {
                    override fun contentType() = body.contentType()
                    override fun contentLength() = body.contentLength()
                    override fun isOneShot() = true
                    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
                },
            ).build()
        }
        val call = transport.newCall(outgoing)
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                try {
                    response.use { r ->
                        val result = RawHttpResponse(r.code, r.body.bytes(), extractHeaders(r))
                        continuation.resume(result)
                    }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                }
            }
        })
        continuation.invokeOnCancellation { call.cancel() }
    }

    private fun extractHeaders(response: Response): Map<String, String> = response.headers.names().associateWith { name ->
        response.header(name) ?: ""
    }.mapKeys { it.key.lowercase() }

    private fun retryDelayMs(headers: Map<String, String>, attempt: Int): Long {
        val hinted = headers["retry-after"]?.let(::parseRetryAfter)
            ?: headers["x-rate-limit-reset"]?.toDoubleOrNull()?.times(1_000)?.toLong()
        // A zero hint arrives at a window edge; retrying at once only meets the same limit again.
        val fallback = 1_000L shl (attempt - 1).coerceAtMost(3)
        return (hinted?.takeIf { it > 0 } ?: fallback).coerceIn(0, MAX_RETRY_DELAY_MS)
    }

    private fun parseRetryAfter(value: String): Long? {
        value.toDoubleOrNull()?.let { return (it * 1_000).toLong() }
        val parser = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("GMT")
        }
        return runCatching { parser.parse(value)?.time?.minus(System.currentTimeMillis()) }.getOrNull()
    }

    private data class RawHttpResponse(
        val statusCode: Int,
        val body: ByteArray?,
        val headers: Map<String, String>,
    )

    internal companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val PDF = "application/pdf".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody()
        private val RETRYABLE_METHODS = setOf("GET", "HEAD", "OPTIONS")
        private const val MAX_RETRIES = 2
        private const val MAX_RETRY_DELAY_MS = 30_000L

        private fun parseBaseUrl(url: String): HttpUrl {
            val parsed = url.trim().toHttpUrl()
            require(
                parsed.username.isEmpty() &&
                    parsed.password.isEmpty() &&
                    parsed.query == null &&
                    parsed.fragment == null,
            ) { "Base URL must not contain user info, a query, or a fragment" }
            return (parsed.toString().trimEnd('/') + "/").toHttpUrl()
        }

        private fun buildClient(baseUrl: String, apiKey: String?, token: String?, timeoutMs: Long, language: String?): OkHttpClient {
            val origin = parseBaseUrl(baseUrl)
            require(apiKey.isNullOrBlank() || token.isNullOrBlank()) {
                "Provide either an API key or a token, not both"
            }
            require(timeoutMs > 0) { "Timeout must be greater than zero" }
            require(
                origin.isHttps || origin.host in LOOPBACK_HOSTS,
            ) { "Non-loopback API URLs require HTTPS" }
            return OkHttpClient.Builder()
                .connectionSpecs(CONNECTION_SPECS)
                .followSslRedirects(false)
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .addNetworkInterceptor { chain ->
                    val request = chain.request()
                    val builder = request.newBuilder()
                        .removeHeader("X-Api-Key")
                        .removeHeader("Authorization")
                        .header("Accept", request.header("Accept") ?: "application/json")
                        .header("User-Agent", SdkConstants.USER_AGENT)
                    val sameOrigin = request.url.scheme == origin.scheme &&
                        request.url.host == origin.host &&
                        request.url.port == origin.port
                    if (sameOrigin) {
                        language?.let { builder.header("Accept-Language", it) }
                        when {
                            !apiKey.isNullOrBlank() -> builder.header("X-Api-Key", apiKey)
                            !token.isNullOrBlank() -> builder.header("Authorization", "Bearer $token")
                        }
                    }
                    chain.proceed(builder.build())
                }
                .build()
        }

        internal fun forTesting(client: OkHttpClient, baseUrl: String): OkHttpApiClient = OkHttpApiClient(client, baseUrl, Unit)

        // HTTPS requires TLS 1.2 or later; cleartext stays for the HTTP base URLs this class accepts.
        private val CONNECTION_SPECS = listOf(
            ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2).build(),
            ConnectionSpec.CLEARTEXT,
        )

        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1")
    }
}
