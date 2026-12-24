package com.assinafy.sdk.exceptions

import com.assinafy.sdk.ApiErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ApiExceptionTest {

    @Test
    fun `refusals preserve localized details with stable codes and nullable field paths`() {
        val error = ApiException.fromResponse(
            400,
            """{"status":400,"code":"InvalidEmail","message":"Invalid address","errors":[
                {"field":"signers[0].email","code":"Invalid","message":"Check address"},
                {"field":null,"code":"NewCode","message":"Check request"}]}""",
        )
        assertThat(error.code).isEqualTo(ApiErrorCode.INVALID_EMAIL)
        assertThat(error.fieldErrors).containsExactly(
            ApiFieldError("signers[0].email", ApiErrorCode.INVALID, "Check address"),
            ApiFieldError(null, "NewCode", "Check request"),
        )
        assertThat(error.fieldErrors.toString()).doesNotContain("Check address")
    }

    @Test
    fun `fromResponse extracts message from a parsed map`() {
        val e = ApiException.fromResponse(400, mapOf("message" to "Bad input", "status" to 400))
        assertThat(e.statusCode).isEqualTo(400)
        assertThat(e.message).isEqualTo("Bad input")
    }

    @Test
    fun `fromResponse parses a raw JSON string body (binary endpoint path)`() {
        val e = ApiException.fromResponse(404, """{"status":404,"message":"Document not found","data":null}""")
        assertThat(e.message).isEqualTo("Document not found")
        @Suppress("UNCHECKED_CAST")
        val data = e.responseData as Map<String, Any>
        assertThat(data["message"]).isEqualTo("Document not found")
    }

    @Test
    fun `fromResponse falls back to the raw string when body is not JSON`() {
        val e = ApiException.fromResponse(502, "upstream unavailable")
        assertThat(e.message).isEqualTo("upstream unavailable")
        assertThat(e.code).isNull()
        assertThat(e.fieldErrors).isEmpty()
    }

    @Test
    fun `fromResponse uses error field when message is absent`() {
        val e = ApiException.fromResponse(403, mapOf("error" to "Forbidden"))
        assertThat(e.message).isEqualTo("Forbidden")
    }

    @Test
    fun `fromResponse defaults the message when nothing usable is present`() {
        val e = ApiException.fromResponse(500, null)
        assertThat(e.message).isEqualTo("API request failed")
        assertThat(e.responseData).isNull()
    }

    @Test
    fun `context omits responseData key when null`() {
        val e = ApiException("boom", 500, null)
        assertThat(e.context).containsEntry("statusCode", 500)
        assertThat(e.context).doesNotContainKey("responseData")
    }
}
