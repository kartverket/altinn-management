package no.kartverket.altinnmanagement.restserver.genericaccessresource

import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.resourceJson
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.genericAccessResourceNotFound
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RestoreGenericAccessResourceTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private fun withValues(delegable: Boolean, visible: Boolean, status: String) = JsonObject(
        Json.parseToJsonElement(resourceJson("GenericAccessResource")).jsonObject.minus(setOf("versionId", "createdAt", "updatedAt")) +
            mapOf(
                "delegable" to JsonPrimitive(delegable),
                "visible" to JsonPrimitive(visible),
                "status" to JsonPrimitive(status),
            ),
    )

    private val withdrawnResource = withValues(delegable = false, visible = false, status = "Withdrawn")

    private fun restored(delegable: Boolean) = withValues(delegable = delegable, visible = true, status = "Completed")

    private fun altinn(
        resource: String = withdrawnResource.toString(),
        getStatus: Int = 200,
        putStatus: Int = 200,
        putBody: String = "",
    ) = OutgoingHttpClient { request ->
        sent += request
        when (request.method) {
            HttpMethod.GET -> response(getStatus, "application/json; charset=utf-8", resource)
            else -> response(putStatus, "application/json; charset=utf-8", putBody)
        }
    }

    private suspend fun ApplicationTestBuilder.restore(body: String, id: String = "acme-matrikkel-brukernavn") =
        client.put("/api/genericaccessresources/$id/restore") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private val puts get() = sent.filter { it.method == HttpMethod.PUT }

    private val sentResource get() = Json.parseToJsonElement(puts.single().body!!.decodeToString()).jsonObject

    private fun validationError(vararg errors: FieldError) =
        ErrorResponse.of(ProblemType.VALIDATION_ERROR, HttpStatusCode.BadRequest, errors = errors.toList())

    private fun malformed(detail: String) = ErrorResponse.of(ProblemType.MALFORMED_REQUEST, HttpStatusCode.BadRequest, detail)

    @Test
    fun `answers with the restored GenericAccessResource`() = testServer(altinn()) {
        val response = restore("""{"delegable":true}""")

        assertEquals(HttpStatusCode.OK, response.status)
        val resource = Json.decodeFromString(GenericAccessResource.serializer(), response.bodyAsText())
        assertEquals("acme-matrikkel-brukernavn", resource.resourceId)
        assertEquals("Completed", resource.status)
        assertEquals(true, resource.delegable)
        assertEquals(true, resource.visible)
    }

    @Test
    fun `makes it visible and Completed, delegable as asked, and keeps the rest of the resource as Altinn has it`() {
        for (delegable in listOf(true, false)) {
            sent.clear()
            testServer(altinn()) {
                restore("""{"delegable":$delegable}""")

                assertEquals(restored(delegable), sentResource, "delegable $delegable")
            }
        }
    }

    @Test
    fun `gives 400 when delegable is missing, without asking Altinn`() = testServer(altinn()) {
        restore("{}").assertProblem(validationError(FieldError("delegable", ValidationCode.MISSING, "delegable is required")))

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 malformed-request for a delegable that is not true or false, or another field, without asking Altinn`() =
        testServer(altinn()) {
            for (body in listOf("""{"delegable":"true"}""", """{"delegable":1}""", """{"delegable":true,"status":"Active"}""")) {
                restore(body).assertProblem(malformed("The body must be a JSON object with only this API's fields, each of the right type"))
            }

            assertTrue(sent.isEmpty(), "Altinn was called: $sent")
        }

    @Test
    fun `gives 400 with Altinn's reason when Altinn will not make it delegable without a delegationDescription`() = testServer(
        altinn(
            putStatus = 400,
            putBody = """{"title":"One or more validation errors occurred.","status":400,""" +
                """"errors":{"RightDescription":["Missing RightDescription in english en"]}}""",
        ),
    ) {
        restore("""{"delegable":true}""").assertProblem(
            ErrorResponse.of(
                ProblemType.UPSTREAM_REJECTED,
                HttpStatusCode.BadRequest,
                "Altinn rejected the change: RightDescription: Missing RightDescription in english en",
            ),
        )
    }

    @Test
    fun `gives 400 for an id Altinn would not accept, without asking Altinn`() = testServer(altinn()) {
        restore("""{"delegable":true}""", id = "Acme-matrikkel").assertProblem(
            validationError(FieldError("id", ValidationCode.INVALID_FORMAT, "id must be 4 or more of a-z, 0-9, _ and -")),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 404 when Altinn has no resource with the id, without changing anything`() =
        testServer(altinn(getStatus = 404, resource = """{"title":"Not Found","status":404}""")) {
            restore("""{"delegable":true}""").assertProblem(genericAccessResourceNotFound)

            assertTrue(puts.isEmpty(), "A resource was put: $puts")
        }
}
