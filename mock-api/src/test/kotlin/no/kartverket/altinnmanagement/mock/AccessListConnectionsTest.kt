package no.kartverket.altinnmanagement.mock

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessListConnectionsTest {

    private val lists = "/resourceregistry/api/v1/access-lists/acme"

    private val connections = "$lists/internt/resource-connections"

    private val write = "altinn:resourceregistry/accesslist.write"

    private suspend fun ApplicationTestBuilder.connect(resource: String, body: String, url: String = connections, scope: String = write) =
        client.put("$url/$resource") {
            header(HttpHeaders.Authorization, "Bearer ${altinnToken(scope)}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun ApplicationTestBuilder.disconnect(resource: String, url: String = connections) =
        client.delete("$url/$resource") { header(HttpHeaders.Authorization, "Bearer ${altinnToken(write)}") }

    private suspend fun ApplicationTestBuilder.read(url: String = connections) =
        client.get(url) { header(HttpHeaders.Authorization, "Bearer ${altinnToken("altinn:resourceregistry/accesslist.read")}") }

    private fun JsonObject.text(field: String) = getValue(field).jsonPrimitive.content

    private fun JsonObject.actions() = this["actionFilters"]?.jsonArray?.map { it.jsonPrimitive.content }

    private fun JsonObject.data() = getValue("data").jsonArray.map { it.jsonObject }

    @Test
    fun `connects a list to a resource for the actions sent, and lists the connection`() = mockApi {
        val response = connect("acme-geonorge", """{"actionFilters":["read","write"]}""")

        assertEquals(HttpStatusCode.OK, response.status)
        val connection = response.json().jsonObject
        assertEquals("acme-geonorge", connection.text("resourceIdentifier"))
        assertEquals(listOf("read", "write"), connection.actions())
        assertTrue(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{6}\+00:00""").matches(connection.text("createdAt")))
        assertEquals(listOf(connection), read().json().jsonObject.data())
    }

    @Test
    fun `replaces the actions of a connection that is there, keeping when it was made`() = mockApi {
        val first = connect("acme-geonorge", """{"actionFilters":["read"]}""").json().jsonObject
        val second = connect("acme-geonorge", """{"actionFilters":["write"]}""").json().jsonObject

        assertEquals(listOf("write"), second.actions())
        assertEquals(first.text("createdAt"), second.text("createdAt"))
        assertEquals(listOf("write"), read().json().jsonObject.data().single().actions())
    }

    @Test
    fun `leaves out the actions of a connection for every action`() = mockApi {
        for (body in listOf("{}", """{"actionFilters":null}""", """{"actionFilters":[]}""")) {
            assertNull(connect("acme-geonorge", body).json().jsonObject.actions(), body)
        }
    }

    @Test
    fun `refuses a resource Altinn does not have, one another organisation owns, and a list that does not exist`() = mockApi {
        val missing = connect("acme-finnes-ikke", "{}")
        assertEquals(HttpStatusCode.BadRequest, missing.status)
        assertEquals("RR-00002", missing.json().jsonObject.text("code"))

        val others = connect("slf-skogtiltakws", "{}")
        assertEquals(HttpStatusCode.Forbidden, others.status)
        assertEquals("RR-00004", others.json().jsonObject.text("code"))

        assertEquals(HttpStatusCode.NotFound, connect("acme-geonorge", "{}", url = "$lists/finnes-ikke/resource-connections").status)
    }

    @Test
    fun `takes the owner of a resource whatever its case`() = mockApi {
        assertEquals(HttpStatusCode.OK, connect("nrl-reporting", "{}").status)
    }

    @Test
    fun `refuses a body that is not an object with a list of actions`() = mockApi {
        for (body in listOf("", "[]", """{"actionFilters":"read"}""", """{"actionFilters":[1]}""")) {
            assertEquals(HttpStatusCode.BadRequest, connect("acme-geonorge", body).status, body)
        }
    }

    @Test
    fun `needs a token that may write lists to connect or disconnect`() = mockApi {
        assertEquals(HttpStatusCode.Forbidden, connect("acme-geonorge", "{}", scope = "altinn:resourceregistry/accesslist.read").status)
        val noToken = client.delete("$connections/acme-geonorge")
        assertEquals(HttpStatusCode.Unauthorized, noToken.status)
    }

    @Test
    fun `disconnects a list and gives the connection as it was, and answers 204 when there is none`() = mockApi {
        val connection = connect("acme-geonorge", """{"actionFilters":["read"]}""").json().jsonObject

        val response = disconnect("acme-geonorge")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(connection, response.json().jsonObject)
        assertEquals(emptyList(), read().json().jsonObject.data())
        assertEquals(HttpStatusCode.NoContent, disconnect("acme-geonorge").status)
    }

    @Test
    fun `gives 404 for the connections of a list that does not exist`() = mockApi {
        assertEquals(HttpStatusCode.NotFound, read("$lists/finnes-ikke/resource-connections").status)
        assertEquals(HttpStatusCode.NotFound, disconnect("acme-geonorge", url = "$lists/finnes-ikke/resource-connections").status)
    }

    @Test
    fun `gives the connections 100 at a time, by resource, with an absolute link to the next page`() =
        mockApi(registry = ResourceRegistry((1..101).map { resource("acme-ressurs-%03d".format(it), 1) })) {
            for (i in (1..101).shuffled()) connect("acme-ressurs-%03d".format(i), "{}")

            val first = read().json().jsonObject
            val next = first.getValue("links").jsonObject.getValue("next").jsonPrimitive.content
            assertTrue(next.startsWith("http://localhost:80$connections?token="), next)
            val second = read(URI(next).run { "$rawPath?$rawQuery" }).json().jsonObject

            val resources = (first.data() + second.data()).map { it.text("resourceIdentifier") }
            assertEquals((1..101).map { "acme-ressurs-%03d".format(it) }, resources)
            assertNull(second.getValue("links").jsonObject["next"])
        }

    @Test
    fun `includes each list's connection to the resource asked for, with its actions only for resource-actions`() = mockApi {
        connect("acme-geonorge", """{"actionFilters":["read"]}""")

        val found = read("$lists?include=resources&resource=acme-geonorge").json().jsonObject.data()
        val internt = found.single { it.text("identifier") == "internt" }.getValue("resourceConnections").jsonArray.single().jsonObject
        assertEquals("acme-geonorge", internt.text("resourceIdentifier"))
        assertNull(internt.actions())
        assertTrue(found.filter { it.text("identifier") != "internt" }.all { it.getValue("resourceConnections").jsonArray.isEmpty() })

        val withActions = read("$lists?include=resource-actions&resource=acme-geonorge").json().jsonObject.data()
            .single { it.text("identifier") == "internt" }.getValue("resourceConnections").jsonArray.single().jsonObject
        assertEquals(listOf("read"), withActions.actions())
    }

    @Test
    fun `refuses to include connections without a resource`() = mockApi {
        val response = read("$lists?include=resources")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        val error = response.json().jsonObject.getValue("validationErrors").jsonArray.single().jsonObject
        assertEquals("RR.VLD-00002", error.text("code"))
    }
}
