package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals

class ListAccessPackagesTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val export = """
        [{"name":"Bransje","type":"Organisasjon","areas":[{"name":"Bygg, anlegg og eiendom",
          "urn":"accesspackage:area:bygg_anlegg_og_eiendom","packages":[{"id":"0195efb8-7c80-7642-b9b8-c748ee4fecd4",
          "name":"Tinglysing eiendom","urn":"urn:altinn:accesspackage:tinglysing-eiendom","isDelegable":true,
          "isAssignable":true,"isResourcePolicyAvailable":true}]}]}]
    """.trimIndent()

    private val altinn = OutgoingHttpClient { request ->
        sent += request
        response(200, "application/json", export)
    }

    @Test
    fun `lists Altinn's access packages in this API's model`() = testServer(altinn) {
        val response = client.get("/api/accesspackages")

        val expected = AccessPackage(
            id = "0195efb8-7c80-7642-b9b8-c748ee4fecd4",
            urn = "urn:altinn:accesspackage:tinglysing-eiendom",
            name = "Tinglysing eiendom",
            area = AccessPackageArea(urn = "accesspackage:area:bygg_anlegg_og_eiendom", name = "Bygg, anlegg og eiendom"),
            group = AccessPackageGroup(name = "Bransje", type = "Organisasjon"),
            isDelegable = true,
            isAssignable = true,
            isResourcePolicyAvailable = true,
        )
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(expected), Json.decodeFromString(ListSerializer(AccessPackage.serializer()), response.bodyAsText()))
        assertEquals("https://platform.tt02.altinn.no/accessmanagement/api/v1/meta/info/accesspackages/export", sent.single().url.toString())
    }
}
