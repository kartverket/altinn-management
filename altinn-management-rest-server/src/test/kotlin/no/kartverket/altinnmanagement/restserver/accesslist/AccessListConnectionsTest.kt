package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.filtering.CLIENT_CERTIFICATE_HEADER
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccessListConnectionsTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val altinnConnection =
        """{"resourceIdentifier":"acme-geonorge","actionFilters":["read"],"createdAt":"2026-11-20T10:15:30+00:00","updatedAt":"2026-11-21T08:00:00+00:00"}"""

    private val connection = AccessListConnection("acme-geonorge", listOf("read"), "2026-11-20T10:15:30+00:00", "2026-11-21T08:00:00+00:00")

    private suspend fun ApplicationTestBuilder.connect(id: String, resource: String, body: String) =
        client.put("/api/accesslists/$id/resources/$resource") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun HttpResponse.connection(): AccessListConnection =
        Json.decodeFromString(AccessListConnection.serializer(), bodyAsText())

    @Test
    fun `answers with the resources the list is connected to`() =
        testServer(altinnAnswering(sent, 200, """{"links":{},"data":[$altinnConnection]}""")) {
            val response = client.get("/api/accesslists/acme-liste/resources")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(listOf(connection), Json.decodeFromString(ListSerializer(AccessListConnection.serializer()), response.bodyAsText()))
            assertEquals("$ALTINN_LISTS/acme-liste/resource-connections", sent.single().url.toString())
        }

    @Test
    fun `lists only the connections to resources the calling app has access to, by exact id or prefix`() {
        val connections = listOf("acme-geonorge", "nrl-a", "acme-matrikkel-api").joinToString { altinnConnection.replace("acme-geonorge", it) }
        testServer(
            altinn = altinnAnswering(sent, 200, """{"links":{},"data":[$connections]}"""),
            filtering = filteringAllowing("""{"exact":["acme-geonorge"],"prefix":["nrl-"]}"""),
        ) {
            val response = client.get("/api/accesslists/acme-liste/resources") { header(CLIENT_CERTIFICATE_HEADER, CERTIFICATE) }

            val resources = Json.decodeFromString(ListSerializer(AccessListConnection.serializer()), response.bodyAsText()).map { it.resourceId }
            assertEquals(listOf("acme-geonorge", "nrl-a"), resources)
        }
    }

    @Test
    fun `gives 400 for the connections when filtering is on and X-Forwarded-Client-Cert is missing, without asking Altinn`() = testServer(
        altinn = altinnAnswering(sent, 200, """{"links":{},"data":[$altinnConnection]}"""),
        filtering = filteringAllowing("""{"exact":["acme-geonorge"],"prefix":[]}"""),
    ) {
        client.get("/api/accesslists/acme-liste/resources").assertProblem(missingClientCertificate)

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 404 for the connections of a list Acme does not have`() = testServer(altinnAnswering(sent, 404)) {
        client.get("/api/accesslists/acme-finnes-ikke/resources").assertProblem(accessListNotFound)
    }

    @Test
    fun `connects the list to the resource for the actions sent, and answers with the connection`() =
        testServer(altinnAnswering(sent, 200, altinnConnection)) {
            val response = connect("acme-liste", "acme-geonorge", """{"actions":["read"]}""")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(connection, response.connection())
            val request = sent.single()
            assertEquals(HttpMethod.PUT, request.method)
            assertEquals("$ALTINN_LISTS/acme-liste/resource-connections/acme-geonorge", request.url.toString())
            assertEquals("""{"actionFilters":["read"]}""", request.body!!.decodeToString())
        }

    @Test
    fun `connects the list for every action when no actions are sent`() = testServer(altinnAnswering(sent, 200, altinnConnection)) {
        connect("acme-liste", "acme-geonorge", "{}")

        assertEquals("""{"actionFilters":[]}""", sent.single().body!!.decodeToString())
    }

    @Test
    fun `gives 404 when Acme has no such list or resource`() = testServer(altinnAnswering(sent, 404)) {
        connect("acme-liste", "acme-geonorge", "{}")
            .assertProblem(ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, NO_LIST_OR_RESOURCE))
    }

    @Test
    fun `gives 400 for an invalid id or body, without asking Altinn`() = testServer(altinnAnswering(sent, 200, altinnConnection)) {
        connect("ACME-LISTE", "acme-geonorge", "{}").assertProblem(invalidId("id"))
        connect("acme-liste", "acme:geonorge", "{}").assertProblem(invalidId("resourceId"))
        client.delete("/api/accesslists/ACME-LISTE/resources/acme-geonorge").assertProblem(invalidId("id"))
        client.delete("/api/accesslists/acme-liste/resources/acme:geonorge").assertProblem(invalidId("resourceId"))
        connect("acme-liste", "acme-geonorge", """{"actions":"read"}""").assertProblem(
            ErrorResponse.of(
                ProblemType.MALFORMED_REQUEST,
                HttpStatusCode.BadRequest,
                "The body must be a JSON object with only this API's fields, each of the right type",
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `disconnects the list from the resource and answers with the connection as it was`() =
        testServer(altinnAnswering(sent, 200, altinnConnection)) {
            val response = client.delete("/api/accesslists/acme-liste/resources/acme-geonorge")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(connection, response.connection())
            val request = sent.single()
            assertEquals(HttpMethod.DELETE, request.method)
            assertEquals("$ALTINN_LISTS/acme-liste/resource-connections/acme-geonorge", request.url.toString())
        }

    @Test
    fun `gives 404 when the list is not connected to the resource`() = testServer(altinnAnswering(sent, 204)) {
        client.delete("/api/accesslists/acme-liste/resources/acme-geonorge")
            .assertProblem(ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, NO_CONNECTION))
    }
}
