package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.http.OutgoingResponse
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.REQUIRE_IF_MATCH
import no.kartverket.altinnmanagement.restserver.problem.STALE_ETAG
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PutAccessListTest {

    private val sent = mutableListOf<OutgoingRequest>()

    /** Altinn that answers a PUT with [put], and a GET with the list at version 8, or with 404 when [exists] is false. */
    private fun altinn(put: OutgoingResponse = taggedList(altinnList("acme-liste", "Ny"), version = 8), exists: Boolean = true) =
        OutgoingHttpClient { request ->
            sent += request
            when {
                request.method == HttpMethod.PUT -> put
                exists -> taggedList(altinnList("acme-liste", "Gammel"), version = 8)
                else -> response(404, "application/json", """{"title":"Not Found","status":404}""")
            }
        }

    private val puts get() = sent.filter { it.method == HttpMethod.PUT }

    private suspend fun ApplicationTestBuilder.put(id: String, body: String, ifMatch: String? = etag(7)) =
        client.put("/api/accesslists/$id") {
            contentType(ContentType.Application.Json)
            ifMatch?.let { header(HttpHeaders.IfMatch, it) }
            setBody(body)
        }

    private val stale = ErrorResponse.of(ProblemType.PRECONDITION_FAILED, HttpStatusCode.PreconditionFailed, STALE_ETAG)

    @Test
    fun `changes the list in Altinn with one PUT, leaving the check of the ETag to Altinn, and answers with it`() =
        testServer(altinn()) {
            val response = put("acme-liste", """{"accessListId":"acme-liste","name":"Ny"}""")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(accessList("acme-liste", "Ny"), response.accessList())
            val put = sent.single()
            assertEquals(HttpMethod.PUT, put.method)
            assertEquals("$ALTINN_LISTS/acme-liste", put.url.toString())
            assertEquals(altinnETag(7), put.headers["If-Match"])
            assertEquals("""{"name":"Ny","description":""}""", put.body!!.decodeToString())
        }

    @Test
    fun `answers with the ETag Altinn gives the changed list`() = testServer(altinn()) {
        assertEquals(etag(8), put("acme-liste", """{"name":"Ny"}""").headers[HttpHeaders.ETag])
    }

    @Test
    fun `gives 404 when Acme has no list with the id, which Altinn does not create`() =
        testServer(altinn(put = response(412, "application/json", ""), exists = false)) {
            put("acme-finnes-ikke", """{"name":"Ny"}""").assertProblem(accessListNotFound)
        }

    @Test
    fun `gives 412 when Altinn has another version of the list than the ETag names`() =
        testServer(altinn(put = response(412, "application/json", ""))) {
            put("acme-liste", """{"name":"Ny"}""").assertProblem(stale)

            assertEquals(altinnETag(7), puts.single().headers["If-Match"])
        }

    @Test
    fun `gives 428 without If-Match or with a star, without asking Altinn`() = testServer(altinn()) {
        for (ifMatch in listOf(null, "*")) {
            put("acme-liste", """{"name":"Ny"}""", ifMatch).assertProblem(
                ErrorResponse.of(ProblemType.PRECONDITION_REQUIRED, HttpStatusCode.PreconditionRequired, REQUIRE_IF_MATCH),
            )
        }

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 for an id with a colon or capital letters, without asking Altinn`() = testServer(altinn()) {
        for (id in listOf("acme:liste", "ACME-LISTE")) put(id, """{"name":"Ny"}""").assertProblem(invalidId("id"))

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 when the name is missing or the body has another id, without asking Altinn`() = testServer(altinn()) {
        put("acme-liste", """{"accessListId":"acme-annen"}""").assertProblem(
            ErrorResponse.of(
                ProblemType.VALIDATION_ERROR,
                HttpStatusCode.BadRequest,
                errors = listOf(
                    FieldError("accessListId", ValidationCode.INVALID_FORMAT, "accessListId must be the id in the path"),
                    FieldError("name", ValidationCode.MISSING, "name is required"),
                ),
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }
}
