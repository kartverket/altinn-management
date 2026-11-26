package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.client.request.delete
import io.ktor.client.request.get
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
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccessListConnectionsTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val altinnConnection =
        """{"resourceIdentifier":"kv-geonorge","actionFilters":["read"],"createdAt":"2026-11-20T10:15:30+00:00","updatedAt":"2026-11-21T08:00:00+00:00"}"""

    private val connection = AccessListConnection("kv-geonorge", listOf("read"), "2026-11-20T10:15:30+00:00", "2026-11-21T08:00:00+00:00")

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
            val response = client.get("/api/accesslists/kv-liste/resources")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(listOf(connection), Json.decodeFromString(ListSerializer(AccessListConnection.serializer()), response.bodyAsText()))
            assertEquals("$ALTINN_LISTS/kv-liste/resource-connections", sent.single().url.toString())
        }

    @Test
    fun `gives 404 for the connections of a list Kartverket does not have`() = testServer(altinnAnswering(sent, 404)) {
        client.get("/api/accesslists/kv-finnes-ikke/resources").assertProblem(accessListNotFound)
    }

    @Test
    fun `connects the list to the resource for the actions sent, and answers with the connection`() =
        testServer(altinnAnswering(sent, 200, altinnConnection)) {
            val response = connect("kv-liste", "kv-geonorge", """{"actions":["read"]}""")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(connection, response.connection())
            val request = sent.single()
            assertEquals(HttpMethod.PUT, request.method)
            assertEquals("$ALTINN_LISTS/kv-liste/resource-connections/kv-geonorge", request.url.toString())
            assertEquals("""{"actionFilters":["read"]}""", request.body!!.decodeToString())
        }

    @Test
    fun `connects the list for every action when no actions are sent`() = testServer(altinnAnswering(sent, 200, altinnConnection)) {
        connect("kv-liste", "kv-geonorge", "{}")

        assertEquals("""{"actionFilters":[]}""", sent.single().body!!.decodeToString())
    }

    @Test
    fun `gives 404 when Kartverket has no such list or resource`() = testServer(altinnAnswering(sent, 404)) {
        connect("kv-liste", "kv-geonorge", "{}")
            .assertProblem(ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, NO_LIST_OR_RESOURCE))
    }

    @Test
    fun `gives 400 for an invalid id or body, without asking Altinn`() = testServer(altinnAnswering(sent, 200, altinnConnection)) {
        connect("KV-LISTE", "kv-geonorge", "{}").assertProblem(invalidId("id"))
        connect("kv-liste", "kv:geonorge", "{}").assertProblem(invalidId("resourceId"))
        client.delete("/api/accesslists/KV-LISTE/resources/kv-geonorge").assertProblem(invalidId("id"))
        client.delete("/api/accesslists/kv-liste/resources/kv:geonorge").assertProblem(invalidId("resourceId"))
        connect("kv-liste", "kv-geonorge", """{"actions":"read"}""").assertProblem(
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
            val response = client.delete("/api/accesslists/kv-liste/resources/kv-geonorge")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(connection, response.connection())
            val request = sent.single()
            assertEquals(HttpMethod.DELETE, request.method)
            assertEquals("$ALTINN_LISTS/kv-liste/resource-connections/kv-geonorge", request.url.toString())
        }

    @Test
    fun `gives 404 when the list is not connected to the resource`() = testServer(altinnAnswering(sent, 204)) {
        client.delete("/api/accesslists/kv-liste/resources/kv-geonorge")
            .assertProblem(ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, NO_CONNECTION))
    }
}
