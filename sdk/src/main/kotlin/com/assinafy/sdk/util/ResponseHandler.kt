package com.assinafy.sdk.util

import com.assinafy.sdk.exceptions.ApiException
import com.assinafy.sdk.exceptions.AssinafyException
import com.assinafy.sdk.exceptions.NetworkException
import com.assinafy.sdk.http.HttpRawResponse
import com.assinafy.sdk.models.PaginatedResult
import com.assinafy.sdk.models.PaginationMeta
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.IOException

internal object ResponseHandler {
    private val GSON: Gson = Gson()
    private val GSON_WITH_NULLS: Gson = GsonBuilder().serializeNulls().create()

    fun toJson(value: Any): String = GSON.toJson(value)

    /**
     * Serializes [value] while keeping explicit `null` entries (e.g. `{"expires_at": null}`).
     * Use this for request bodies where a `null` value is semantically meaningful, since the
     * default serializer omits null entries entirely.
     */
    fun toJsonAllowNulls(value: Any): String = GSON_WITH_NULLS.toJson(value)

    /** Maps an already-unwrapped `data` element onto [type]. */
    fun <T> fromJson(element: JsonElement, type: Class<T>): T = try {
        GSON.fromJson(element, type)
    } catch (error: JsonParseException) {
        throw AssinafyException("Failed to parse response data", cause = error)
    }

    fun <T> handle(response: HttpRawResponse, type: Class<T>): T {
        validateSuccess(response)
        return parseEnvelope(response.body, type, response.headers)
    }

    fun handleMap(response: HttpRawResponse): Map<String, Any> {
        validateSuccess(response)
        return parseEnvelopeAsMap(response.body, response.headers)
    }

    fun <T> handleList(response: HttpRawResponse, elementType: Class<T>): PaginatedResult<T> {
        validateSuccess(response)
        return PaginatedResult(
            data = parseListData(response.body, elementType, response.headers),
            meta = parsePaginationMeta(response.headers),
        )
    }

    fun handleVoid(response: HttpRawResponse) {
        validateSuccess(response)
        if (!response.body.isNullOrBlank()) readBody(response.body, response.headers) { _, _ -> }
    }

    fun toSdkException(e: Throwable, label: String): AssinafyException = when (e) {
        is AssinafyException -> e
        is IOException -> NetworkException("$label: ${e.message}", e)
        else -> AssinafyException("$label: ${e.message}", emptyMap(), e)
    }

    private fun validateSuccess(response: HttpRawResponse) {
        if (response.statusCode !in 200..299) {
            throw ApiException.fromResponse(response.statusCode, tryParseBody(response.body), response.headers)
        }
    }

    private fun tryParseBody(body: String?): Any? {
        if (body.isNullOrBlank()) return null
        return try {
            GSON.fromJson(body, object : TypeToken<Map<String, Any>>() {}.type)
        } catch (e: Exception) {
            body
        }
    }

    /** Passes the parsed body and its envelope, if it has one, to [read] once the envelope reports success. */
    private fun <T> readBody(body: String, headers: Map<String, String>, read: (JsonElement, Envelope?) -> T): T = try {
        val root = JsonParser.parseString(body)
        val envelope = parseEnvelopeOrNull(root)
        if (envelope != null && envelope.status !in 200..299) {
            throw ApiException.fromResponse(envelope.status, envelope.asMap(), headers)
        }
        read(root, envelope)
    } catch (e: AssinafyException) {
        throw e
    } catch (e: Exception) {
        throw AssinafyException("Failed to parse response: ${e.message}", emptyMap(), e)
    }

    private fun <T> parseEnvelope(body: String?, type: Class<T>, headers: Map<String, String>): T {
        if (body.isNullOrBlank()) {
            throw AssinafyException("Empty response body where ${type.simpleName} was expected")
        }
        return readBody(body, headers) { root, envelope ->
            val data = if (envelope == null) root else envelope.data
            if (data == null || data.isJsonNull) {
                throw AssinafyException("Empty response data where ${type.simpleName} was expected")
            }
            GSON.fromJson(data, type)
        }
    }

    private fun parseEnvelopeAsMap(body: String?, headers: Map<String, String>): Map<String, Any> {
        if (body.isNullOrBlank()) return emptyMap()
        return readBody(body, headers) { root, envelope ->
            val data = if (envelope == null) root as? JsonObject else envelope.data
            when {
                data == null || data.isJsonNull -> emptyMap()
                data is JsonObject -> data.toPlainMap()
                else -> mapOf("data" to GSON.fromJson(data, Any::class.java))
            }
        }
    }

    private class Envelope(
        val status: Int,
        val message: String?,
        val data: JsonElement?,
        private val root: JsonObject,
    ) {
        fun asMap(): Map<String, Any> = root.toPlainMap()
    }

    private fun parseEnvelopeOrNull(root: JsonElement): Envelope? {
        if (root !is JsonObject || !root.has("status")) return null
        val statusNode = root.get("status")
        val status = if (statusNode.isJsonPrimitive && statusNode.asJsonPrimitive.isNumber) {
            statusNode.asString.toIntOrNull()
        } else {
            null
        }
        if (status == null) throw AssinafyException("Malformed response envelope: status must be an integer")
        return Envelope(
            status = status,
            message = root.get("message")?.takeUnless(JsonElement::isJsonNull)?.asString,
            data = root.get("data"),
            root = root,
        )
    }

    private fun JsonObject.toPlainMap(): Map<String, Any> = GSON.fromJson(this, object : TypeToken<Map<String, Any>>() {}.type)

    private fun <T> parseListData(body: String?, elementType: Class<T>, headers: Map<String, String>): List<T> {
        if (body.isNullOrBlank()) throw AssinafyException("Empty response body where a list was expected")
        return readBody(body, headers) { root, envelope ->
            when {
                envelope != null -> extractArray(envelope.data, elementType)
                root is JsonArray -> extractArray(root, elementType)
                root is JsonObject -> extractArray(root.get("data"), elementType)
                else -> throw AssinafyException("Malformed list response: expected an array")
            }
        }
    }

    private fun <T> extractArray(element: JsonElement?, elementType: Class<T>): List<T> {
        if (element == null) throw AssinafyException("Malformed list response: data is missing")
        if (element.isJsonNull) return emptyList()
        if (element is JsonArray) {
            return element.map { GSON.fromJson(it, elementType) }
        }
        if (element is JsonObject && element.has("data")) {
            return extractArray(element.get("data"), elementType)
        }
        throw AssinafyException("Malformed list response: data must be an array")
    }

    private fun parsePaginationMeta(headers: Map<String, String>): PaginationMeta? {
        if (headers.isEmpty()) return null
        // Normalize so the lookup does not depend on the caller having lowercased header keys.
        val lc = headers.entries.associate { it.key.lowercase() to it.value }
        val currentPage = lc["x-pagination-current-page"]?.trim()?.toIntOrNull()
        val perPage = lc["x-pagination-per-page"]?.trim()?.toIntOrNull()
        val total = lc["x-pagination-total-count"]?.trim()?.toIntOrNull()
        val lastPage = lc["x-pagination-page-count"]?.trim()?.toIntOrNull()
        return if (listOf(currentPage, perPage, total, lastPage).all { it == null }) {
            null
        } else {
            PaginationMeta(currentPage, lastPage, perPage, total)
        }
    }
}
