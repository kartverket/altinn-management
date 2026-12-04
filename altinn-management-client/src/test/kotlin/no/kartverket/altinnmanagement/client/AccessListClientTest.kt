package no.kartverket.altinnmanagement.client

import kotlinx.coroutines.runBlocking
import no.kartverket.altinnmanagement.client.auth.AccessToken
import no.kartverket.altinnmanagement.client.auth.AccessTokenProvider
import no.kartverket.altinnmanagement.client.exception.AccessListAlreadyExistsException
import no.kartverket.altinnmanagement.client.exception.AltinnException
import no.kartverket.altinnmanagement.client.exception.AltinnRejectedException
import no.kartverket.altinnmanagement.client.exception.InvalidPageTokenException
import no.kartverket.altinnmanagement.client.exception.UnknownOrganisationException
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.http.OutgoingResponse
import no.kartverket.altinnmanagement.client.support.recording
import no.kartverket.altinnmanagement.client.support.response
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessListClientTest {

    private val sent = mutableListOf<OutgoingRequest>()
    private val refused = mutableListOf<AccessToken>()

    private val tokens = object : AccessTokenProvider {
        override suspend fun accessToken() = AccessToken.of("token")

        override suspend fun refused(token: AccessToken) {
            refused += token
        }
    }

    private val lists = "https://platform.tt02.altinn.no/resourceregistry/api/v1/access-lists/kv"

    private fun list(id: String, connections: String = "") = """
        {
          "urn": "urn:altinn:access-list:kv:$id",
          "identifier": "$id",
          "name": "Name of $id",
          "description": "",
          "createdAt": "2026-11-20T10:15:30.123456+00:00",
          "updatedAt": "2026-11-21T08:00:00+00:00"$connections
        }
    """.trimIndent()

    // Altinn gives every list its connections to the resource asked for, which is an empty array for most
    private fun listConnectedTo(id: String, vararg resources: String) = list(
        id,
        resources.joinToString(",", """, "resourceConnections": [""", "]") {
            """{"resourceIdentifier":"$it","createdAt":"2026-11-20T10:15:30+00:00","updatedAt":"2026-11-20T10:15:30+00:00"}"""
        },
    )

    private val geonorge = ResourceId.of("kv-geonorge")

    private fun json(status: Int, body: String) = response(status, "application/json", body)

    private val kvNy = AccessList(
        accessListId = "kv-ny",
        urn = "urn:altinn:access-list:kv:kv-ny",
        name = "Name of kv-ny",
        description = "",
        createdAt = "2026-11-20T10:15:30.123456+00:00",
        updatedAt = "2026-11-21T08:00:00+00:00",
    )

    // Every way of changing a list, so that each can be checked for what they share
    private val writes: List<suspend ResourceRegistryClient.() -> Any?> = listOf(
        { createAccessList("kv-ny", "Ny", null) },
        { updateAccessList("kv-ny", "Ny", null) },
        { deleteAccessList("kv-ny") },
        { connectAccessList("kv-ny", geonorge, emptyList()) },
        { disconnectAccessList("kv-ny", geonorge) },
    )

    // Every call on a list's members, which do not read what Altinn answers to a change
    private val memberCalls: List<suspend ResourceRegistryClient.() -> Any?> = listOf(
        { listAccessListMembers("kv-ny") },
        { addAccessListMember("kv-ny", "991825827") },
        { removeAccessListMember("kv-ny", "991825827") },
    )

    private fun connection(resource: String, actions: String = "") =
        """{"resourceIdentifier":"$resource",$actions"createdAt":"2026-11-20T10:15:30+00:00","updatedAt":"2026-11-21T08:00:00+00:00"}"""

    private fun geonorgeConnection(actions: List<String> = emptyList()) =
        AccessListConnection("kv-geonorge", actions, "2026-11-20T10:15:30+00:00", "2026-11-21T08:00:00+00:00")

    private fun altinnProblem(status: Int, code: String) =
        json(status, """{"type":"urn:altinn:error:$code","title":"Problem","status":$status,"code":"$code"}""")

    private fun client(accessTokenProvider: AccessTokenProvider? = tokens, answer: (OutgoingRequest) -> OutgoingResponse) =
        ResourceRegistryClient(AltinnEnvironment.TT02.platformBaseUrl, recording(sent, answer), accessTokenProvider)

    @Test
    fun `gives the lists from every page, asking for the next page on its own URL with only the link's token`(): Unit = runBlocking {
        val client = client { request ->
            if (request.url.query == null) {
                json(200, """{"links":{"next":"https://elsewhere.example/access-lists/kv?token=InRlc3QyMCI&includes=resources"},"data":[${list("kv-a")}]}""")
            } else {
                json(200, """{"links":{},"data":[${list("kv-b")}]}""")
            }
        }

        assertEquals(listOf("kv-a", "kv-b"), client.listAccessLists().map { it.accessListId })
        assertEquals(listOf(lists, "$lists?token=InRlc3QyMCI"), sent.map { it.url.toString() })
        assertTrue(sent.all { it.headers["Authorization"] == "Bearer token" }, sent.toString())
    }

    @Test
    fun `gives only the lists connected to the resource`(): Unit = runBlocking {
        val client = client {
            json(200, """{"links":{},"data":[${listConnectedTo("kv-a")},${listConnectedTo("kv-b", "kv-geonorge")}]}""")
        }

        assertEquals(listOf("kv-b"), client.listAccessLists(geonorge).map { it.accessListId })
        assertEquals("$lists?include=resources&resource=kv-geonorge", sent.single().url.toString())
    }

    @Test
    fun `asks for every page with the resource, since Altinn's link to the next page leaves it out`(): Unit = runBlocking {
        val client = client { request ->
            if ("token=" !in request.url.query) {
                json(200, """{"links":{"next":"$lists?token=ImtiLWEi&includes=resources"},"data":[${listConnectedTo("kv-a")}]}""")
            } else {
                json(200, """{"links":{},"data":[${listConnectedTo("kv-b", "kv-geonorge")}]}""")
            }
        }

        assertEquals(listOf("kv-b"), client.listAccessLists(geonorge).map { it.accessListId })
        assertEquals(
            listOf(
                "$lists?include=resources&resource=kv-geonorge",
                "$lists?include=resources&resource=kv-geonorge&token=ImtiLWEi",
            ),
            sent.map { it.url.toString() },
        )
    }

    @Test
    fun `creates a list with PUT, telling Altinn to take it only when it has no list with the id`(): Unit = runBlocking {
        val list = client { json(200, list("kv-ny")) }.createAccessList("kv-ny", "Ny", "Om lista")

        assertEquals(kvNy, list)
        val request = sent.single()
        assertEquals(HttpMethod.PUT, request.method)
        assertEquals("$lists/kv-ny", request.url.toString())
        assertEquals("*", request.headers["If-None-Match"])
        assertEquals(null, request.headers["If-Match"])
        assertEquals("application/json", request.headers["Content-Type"])
        assertEquals("Bearer token", request.headers["Authorization"])
        assertEquals("""{"name":"Ny","description":"Om lista"}""", request.body!!.decodeToString())
    }

    @Test
    fun `fails to create a list when Altinn has one with the id`(): Unit = runBlocking {
        val e = assertFailsWith<AccessListAlreadyExistsException> { client { json(412, "") }.createAccessList("kv-ny", "Ny", null) }

        assertEquals("kv-ny", e.accessListId)
    }

    @Test
    fun `changes a list with PUT, telling Altinn to take it only when it has the list, and empties a left out description`(): Unit =
        runBlocking {
            val list = client { json(200, list("kv-ny")) }.updateAccessList("kv-ny", "Ny", null)

            assertEquals(kvNy, list)
            val request = sent.single()
            assertEquals(HttpMethod.PUT, request.method)
            assertEquals("$lists/kv-ny", request.url.toString())
            assertEquals("*", request.headers["If-Match"])
            assertEquals(null, request.headers["If-None-Match"])
            assertEquals("""{"name":"Ny","description":""}""", request.body!!.decodeToString())
        }

    @Test
    fun `changes no list when Altinn has none with the id`(): Unit = runBlocking {
        assertNull(client { json(412, "") }.updateAccessList("kv-ny", "Ny", null))
    }

    @Test
    fun `deletes a list and gives it as it was`(): Unit = runBlocking {
        val list = client { json(200, list("kv-ny")) }.deleteAccessList("kv-ny")

        assertEquals(kvNy, list)
        val request = sent.single()
        assertEquals(HttpMethod.DELETE, request.method)
        assertEquals("$lists/kv-ny", request.url.toString())
        assertEquals("Bearer token", request.headers["Authorization"])
    }

    @Test
    fun `deletes no list when Altinn has none with the id`(): Unit = runBlocking {
        assertNull(client { response(204, "application/json", "") }.deleteAccessList("kv-ny"))
    }

    @Test
    fun `keeps the id of a list to change in one path segment`(): Unit = runBlocking {
        val client = client { json(200, list("kv-ny")) }
        client.createAccessList("a/b c", "Ny", null)
        client.updateAccessList("a/b c", "Ny", null)
        client.deleteAccessList("a/b c")

        assertEquals(List(3) { "$lists/a%2Fb%20c" }, sent.map { it.url.toString() })
    }

    @Test
    fun `gives Altinn's reasons when it rejects a change to a list`(): Unit = runBlocking {
        val answer = json(400, """{"title":"Bad Request","status":400,"errors":{"Name":["The Name field is required."]}}""")
        for (write in writes) {
            val e = assertFailsWith<AltinnRejectedException> { client { answer }.write() }
            assertEquals(listOf("Name: The Name field is required."), e.reasons)
        }
    }

    @Test
    fun `gives the resources a list is connected to from every page, with no actions for a connection for every action`(): Unit =
        runBlocking {
            val client = client { request ->
                if (request.url.query == null) {
                    val next = "https://elsewhere.example/access-lists/kv/kv-ny/resource-connections?token=eyJ2Ijo0fQ"
                    json(200, """{"links":{"next":"$next"},"data":[${connection("kv-geonorge", """"actionFilters":["read"],""")}]}""")
                } else {
                    json(200, """{"links":{},"data":[${connection("kv-matrikkel")}]}""")
                }
            }

            val connections = client.listAccessListConnections("kv-ny")

            val matrikkel = AccessListConnection("kv-matrikkel", emptyList(), "2026-11-20T10:15:30+00:00", "2026-11-21T08:00:00+00:00")
            assertEquals(listOf(geonorgeConnection(listOf("read")), matrikkel), connections)
            assertEquals(
                listOf("$lists/kv-ny/resource-connections", "$lists/kv-ny/resource-connections?token=eyJ2Ijo0fQ"),
                sent.map { it.url.toString() },
            )
            assertTrue(sent.all { it.headers["Authorization"] == "Bearer token" }, sent.toString())
        }

    @Test
    fun `gives no connections when Altinn has no list with the id`(): Unit = runBlocking {
        assertNull(client { json(404, "") }.listAccessListConnections("kv-finnes-ikke"))
    }

    @Test
    fun `connects a list to a resource with PUT, sending the actions, and gives the connection as Altinn has it`(): Unit = runBlocking {
        val answer = json(200, connection("kv-geonorge", """"actionFilters":["read","write"],"""))

        val connection = client { answer }.connectAccessList("kv-ny", geonorge, listOf("read", "write"))

        assertEquals(geonorgeConnection(listOf("read", "write")), connection)
        val request = sent.single()
        assertEquals(HttpMethod.PUT, request.method)
        assertEquals("$lists/kv-ny/resource-connections/kv-geonorge", request.url.toString())
        assertEquals("application/json", request.headers["Content-Type"])
        assertEquals("Bearer token", request.headers["Authorization"])
        assertEquals("""{"actionFilters":["read","write"]}""", request.body!!.decodeToString())
    }

    @Test
    fun `sends no actions for a connection for every action`(): Unit = runBlocking {
        val connection = client { json(200, connection("kv-geonorge")) }.connectAccessList("kv-ny", geonorge, emptyList())

        assertEquals(geonorgeConnection(), connection)
        assertEquals("""{"actionFilters":[]}""", sent.single().body!!.decodeToString())
    }

    @Test
    fun `connects nothing when Altinn has no such resource, another organisation owns it, or there is no list`(): Unit = runBlocking {
        for (answer in listOf(altinnProblem(400, "RR-00002"), altinnProblem(403, "RR-00004"), json(404, ""))) {
            assertNull(client { answer }.connectAccessList("kv-ny", geonorge, emptyList()), answer.toString())
        }
    }

    @Test
    fun `fails to connect when Altinn refuses for another reason than the resource`(): Unit = runBlocking {
        assertFailsWith<AltinnException> { client { json(403, "") }.connectAccessList("kv-ny", geonorge, emptyList()) }
        assertFailsWith<AltinnRejectedException> {
            client { altinnProblem(400, "STD-00000") }.connectAccessList("kv-ny", geonorge, emptyList())
        }
    }

    @Test
    fun `disconnects a list from a resource and gives the connection as it was`(): Unit = runBlocking {
        val connection = client { json(200, connection("kv-geonorge")) }.disconnectAccessList("kv-ny", geonorge)

        assertEquals(geonorgeConnection(), connection)
        val request = sent.single()
        assertEquals(HttpMethod.DELETE, request.method)
        assertEquals("$lists/kv-ny/resource-connections/kv-geonorge", request.url.toString())
        assertEquals("Bearer token", request.headers["Authorization"])
    }

    @Test
    fun `disconnects nothing when the list has no connection to the resource, or there is no list`(): Unit = runBlocking {
        for (answer in listOf(json(204, ""), json(404, ""))) {
            assertNull(client { answer }.disconnectAccessList("kv-ny", geonorge), answer.toString())
        }
    }

    @Test
    fun `keeps the id of a list to connect in one path segment`(): Unit = runBlocking {
        val client = client { json(404, "") }
        client.listAccessListConnections("a/b c")
        client.connectAccessList("a/b c", geonorge, emptyList())
        client.disconnectAccessList("a/b c", geonorge)

        assertEquals(
            listOf("$lists/a%2Fb%20c/resource-connections") + List(2) { "$lists/a%2Fb%20c/resource-connections/kv-geonorge" },
            sent.map { it.url.toString() },
        )
    }

    @Test
    fun `gives a connection's resource id as Altinn has it, also one outside the rule for a new resource's id`(): Unit = runBlocking {
        val connections = client { json(200, """{"links":{},"data":[${connection("App_KV_Gammel")}]}""") }.listAccessListConnections("kv-ny")
        assertEquals(listOf("App_KV_Gammel"), connections?.map { it.resourceId })
    }

    @Test
    fun `fails when Altinn leaves out when a connection was made or changed`(): Unit = runBlocking {
        val answer = json(200, """{"resourceIdentifier":"kv-geonorge","updatedAt":"2026-11-21T08:00:00+00:00"}""")
        assertFailsWith<AltinnException> { client { answer }.connectAccessList("kv-ny", geonorge, emptyList()) }
    }

    @Test
    fun `gives a list as Altinn has it`(): Unit = runBlocking {
        val list = client { json(200, list("kv-matrikkel-kunder")) }.getAccessList("kv-matrikkel-kunder")

        val expected = AccessList(
            accessListId = "kv-matrikkel-kunder",
            urn = "urn:altinn:access-list:kv:kv-matrikkel-kunder",
            name = "Name of kv-matrikkel-kunder",
            description = "",
            createdAt = "2026-11-20T10:15:30.123456+00:00",
            updatedAt = "2026-11-21T08:00:00+00:00",
        )
        assertEquals(expected, list)
        assertEquals("$lists/kv-matrikkel-kunder", sent.single().url.toString())
    }

    @Test
    fun `keeps an id in one path segment`(): Unit = runBlocking {
        client { json(404, "") }.getAccessList("a/b c")

        assertEquals("$lists/a%2Fb%20c", sent.single().url.toString())
    }

    @Test
    fun `gives no list when Altinn has none with the id`(): Unit = runBlocking {
        assertNull(client { json(404, """{"title":"Not Found","status":404}""") }.getAccessList("kv-finnes-ikke"))
    }

    private fun member(partyUuid: String, organisationNumber: String? = null): String {
        val number = organisationNumber?.let { ""","urn:altinn:organization:identifier-no":"$it"""" }.orEmpty()
        return """{"id":"urn:altinn:party:uuid:$partyUuid","since":"2026-11-20T10:15:30.123456+00:00",""" +
            """"identifiers":{"urn:altinn:party:uuid":"$partyUuid","urn:altinn:party:id":50001234$number}}"""
    }

    @Test
    fun `gives one page of members, with the organisation number only for an organisation, and the next page's token`(): Unit =
        runBlocking {
            val client = client { request ->
                if (request.url.query == null) {
                    json(200, """{"links":{"next":"https://elsewhere.example/members?token=eyJ2Ijo0Mn0"},"data":[${member("a1", "991825827")}]}""")
                } else {
                    json(200, """{"links":{},"data":[${member("b2")}]}""")
                }
            }

            val first = client.listAccessListMembers("kv-ny")
            val last = client.listAccessListMembers("kv-ny", first!!.nextPageToken)

            val since = "2026-11-20T10:15:30.123456+00:00"
            assertEquals(AccessListMemberPage(listOf(AccessListMember("991825827", since)), "eyJ2Ijo0Mn0"), first)
            assertEquals(AccessListMemberPage(listOf(AccessListMember(null, since)), null), last)
            assertEquals(listOf("$lists/kv-ny/members", "$lists/kv-ny/members?token=eyJ2Ijo0Mn0"), sent.map { it.url.toString() })
            assertTrue(sent.all { it.headers["Authorization"] == "Bearer token" }, sent.toString())
        }

    @Test
    fun `fails with InvalidPageTokenException when Altinn cannot read the page token or the list has changed`(): Unit = runBlocking {
        for (status in listOf(400, 412)) {
            assertFailsWith<InvalidPageTokenException> { client { json(status, "") }.listAccessListMembers("kv-ny", "eyJ2Ijo0Mn0") }
        }
        assertFailsWith<AltinnException> { client { json(400, "") }.listAccessListMembers("kv-ny") }
    }

    @Test
    fun `gives no members when Altinn has no list with the id`(): Unit = runBlocking {
        assertNull(client { json(404, "") }.listAccessListMembers("kv-finnes-ikke"))
    }

    @Test
    fun `adds and removes an organisation by its URN, and tells whether Altinn has the list`(): Unit = runBlocking {
        val client = client { request -> json(if ("finnes-ikke" in request.url.path) 404 else 200, """{"links":{},"data":[]}""") }

        assertTrue(client.addAccessListMember("kv-ny", "991825827"))
        assertTrue(client.removeAccessListMember("kv-ny", "991825827"))
        assertEquals(false, client.addAccessListMember("kv-finnes-ikke", "991825827"))
        assertEquals(false, client.removeAccessListMember("kv-finnes-ikke", "991825827"))

        assertEquals(listOf(HttpMethod.POST, HttpMethod.DELETE), sent.take(2).map { it.method })
        assertTrue(sent.take(2).all { it.url.toString() == "$lists/kv-ny/members" }, sent.toString())
        assertTrue(sent.all { it.headers["Authorization"] == "Bearer token" }, sent.toString())
        assertTrue(
            sent.take(2).all { it.body!!.decodeToString() == """{"data":["urn:altinn:organization:identifier-no:991825827"]}""" },
            sent.toString(),
        )
    }

    @Test
    fun `fails with UnknownOrganisationException when Altinn does not know an organisation`(): Unit = runBlocking {
        val client = client {
            json(400, """{"type":"urn:altinn:error:RR-00001","title":"One or more party references not found.","status":400,"code":"RR-00001"}""")
        }

        assertFailsWith<UnknownOrganisationException> { client.addAccessListMember("kv-ny", "991825827") }
        assertFailsWith<UnknownOrganisationException> { client.removeAccessListMember("kv-ny", "991825827") }
    }

    @Test
    fun `fails when Altinn answers members with an error, something else than members, or a next page without a token`(): Unit =
        runBlocking {
            val answers = listOf(
                json(500, ""),
                json(200, "[]"),
                json(200, """{"links":{"next":"$lists/kv-ny/members"},"data":[]}"""),
            )
            for (answer in answers) {
                assertFailsWith<AltinnException>(answer.toString()) { client { answer }.listAccessListMembers("kv-ny") }
            }
            assertFailsWith<AltinnException> { client { json(500, "") }.addAccessListMember("kv-ny", "991825827") }
            assertFailsWith<AltinnException> { client { json(500, "") }.removeAccessListMember("kv-ny", "991825827") }
        }

    @Test
    fun `refuses to read access lists without an AccessTokenProvider, before asking Altinn`(): Unit = runBlocking {
        val client = client(accessTokenProvider = null) { json(200, "") }

        assertFailsWith<IllegalStateException> { client.listAccessLists() }
        assertFailsWith<IllegalStateException> { client.listAccessLists(geonorge) }
        assertFailsWith<IllegalStateException> { client.getAccessList("kv-a") }
        assertFailsWith<IllegalStateException> { client.listAccessListConnections("kv-a") }
        for (write in writes + memberCalls) assertFailsWith<IllegalStateException> { client.write() }
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `drops a token Altinn refuses, so the next call gets a new one`(): Unit = runBlocking {
        val client = client { json(401, "") }

        assertFailsWith<AltinnException> { client.listAccessLists() }
        assertFailsWith<AltinnException> { client.listAccessLists(geonorge) }
        assertFailsWith<AltinnException> { client.getAccessList("kv-a") }
        assertFailsWith<AltinnException> { client.listAccessListConnections("kv-a") }
        for (write in writes + memberCalls) assertFailsWith<AltinnException> { client.write() }
        assertEquals(List(12) { "token" }, refused.map { it.value })
    }

    @Test
    fun `fails when Altinn answers with an error or with something else than a list`(): Unit = runBlocking {
        for (answer in listOf(json(500, ""), json(200, "[]"))) {
            assertFailsWith<AltinnException>(answer.toString()) { client { answer }.getAccessList("kv-a") }
            for (write in writes) assertFailsWith<AltinnException>(answer.toString()) { client { answer }.write() }
        }
    }

    @Test
    fun `fails when Altinn answers a list with an error, something else than lists, or a next page without a token`(): Unit = runBlocking {
        val answers = listOf(
            json(403, ""),
            json(200, "[]"),
            json(200, """{"links":{"next":"https://platform.tt02.altinn.no/resourceregistry/api/v1/access-lists/kv"},"data":[]}"""),
        )
        for (answer in answers) {
            assertFailsWith<AltinnException>(answer.toString()) { client { answer }.listAccessLists() }
            assertFailsWith<AltinnException>(answer.toString()) { client { answer }.listAccessLists(geonorge) }
            assertFailsWith<AltinnException>(answer.toString()) { client { answer }.listAccessListConnections("kv-a") }
        }
    }
}
