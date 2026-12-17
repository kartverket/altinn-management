package no.kartverket.altinnmanagement.restserver.maskinportenschema

import io.ktor.client.request.put
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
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
import no.kartverket.altinnmanagement.restserver.maskinportenSchemaNotFound
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RestoreMaskinportenSchemaTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private fun withValues(delegable: Boolean, visible: Boolean, status: String) = JsonObject(
        Json.parseToJsonElement(resourceJson()).jsonObject.minus(setOf("versionId", "createdAt", "updatedAt")) + mapOf(
            "delegable" to JsonPrimitive(delegable),
            "visible" to JsonPrimitive(visible),
            "status" to JsonPrimitive(status),
        ),
    )

    private val withdrawnResource = withValues(delegable = false, visible = false, status = "Withdrawn")

    private val restoredResource = withValues(delegable = true, visible = true, status = "Completed")

    private fun altinn(
        resource: String = withdrawnResource.toString(),
        getStatus: Int = 200,
    ) = OutgoingHttpClient { request ->
        sent += request
        when (request.method) {
            HttpMethod.GET -> response(getStatus, "application/json; charset=utf-8", resource)
            else -> response(200, "application/json; charset=utf-8", "")
        }
    }

    private suspend fun ApplicationTestBuilder.restore(id: String = "acme-matrikkel-brukernavn") =
        client.put("/api/maskinportenschemas/$id/restore")

    private val puts get() = sent.filter { it.method == HttpMethod.PUT }

    private val sentResource get() = Json.parseToJsonElement(puts.single().body!!.decodeToString()).jsonObject

    @Test
    fun `answers with the restored MaskinportenSchema`() = testServer(altinn()) {
        val response = restore()

        assertEquals(HttpStatusCode.OK, response.status)
        val schema = Json.decodeFromString(MaskinportenSchema.serializer(), response.bodyAsText())
        assertEquals("Completed", schema.status)
        assertEquals(true, schema.delegable)
        assertEquals(true, schema.visible)
        assertEquals(listOf("acme:matrikkel:brukernavn"), schema.scopes)
    }

    @Test
    fun `makes it delegable, visible and Completed, and keeps the rest of the resource as Altinn has it`() = testServer(altinn()) {
        restore()

        assertEquals(restoredResource, sentResource)
    }

    @Test
    fun `gives 409 when the resource is not withdrawn, without changing anything`() =
        testServer(altinn(resource = resourceJson().replace("\"Completed\"", "\"Active\""))) {
            restore().assertProblem(ErrorResponse.of(ProblemType.CONFLICT, HttpStatusCode.Conflict, "The resource is not withdrawn"))

            assertTrue(puts.isEmpty(), "A resource was put: $puts")
        }

    @Test
    fun `gives 400 for an id Altinn would not accept, without asking Altinn`() = testServer(altinn()) {
        restore("Acme-matrikkel").assertProblem(
            ErrorResponse.of(
                ProblemType.VALIDATION_ERROR,
                HttpStatusCode.BadRequest,
                errors = listOf(FieldError("id", ValidationCode.INVALID_FORMAT, "id must be 4 or more of a-z, 0-9, _ and -")),
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 404 when Altinn has no resource with the id, without changing anything`() =
        testServer(altinn(getStatus = 404, resource = """{"title":"Not Found","status":404}""")) {
            restore().assertProblem(maskinportenSchemaNotFound)

            assertTrue(puts.isEmpty(), "A resource was put: $puts")
        }
}
