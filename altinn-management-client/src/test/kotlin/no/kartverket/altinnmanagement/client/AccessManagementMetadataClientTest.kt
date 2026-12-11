package no.kartverket.altinnmanagement.client

import kotlinx.coroutines.runBlocking
import no.kartverket.altinnmanagement.client.exception.AltinnException
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.http.OutgoingResponse
import no.kartverket.altinnmanagement.client.support.recording
import no.kartverket.altinnmanagement.client.support.response
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AccessManagementMetadataClientTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private fun client(answer: (OutgoingRequest) -> OutgoingResponse) =
        AccessManagementMetadataClient(AltinnEnvironment.TT02.platformBaseUrl, recording(sent, answer))

    private fun json(status: Int, body: String) = response(status, "application/json", body)

    // Shaped like Altinn's export: each package also holds its area and type, which the client reads from the tree
    private val export = """
        [
          {
            "id": "3757643a-316d-4d0e-a52b-4dc7cdebc0b4",
            "name": "Bransje",
            "urn": null,
            "description": "For bransje grupper",
            "type": "Organisasjon",
            "areas": [
              {
                "id": "536b317c-ef85-45d4-9b48-6511578e1952",
                "name": "Bygg, anlegg og eiendom",
                "urn": "accesspackage:area:bygg_anlegg_og_eiendom",
                "description": "Dette fullmaktsområdet omfatter tilgangspakker knyttet til bygg, anlegg og eiendom.",
                "iconUrl": "https://altinncdn.no/authorization/accesspackageicons/Altinn_Bygg-anlegg-og-eiendom_HandHouse.svg",
                "group": null,
                "packages": [
                  {
                    "id": "0195efb8-7c80-7642-b9b8-c748ee4fecd4",
                    "name": "Tinglysing eiendom",
                    "urn": "urn:altinn:accesspackage:tinglysing-eiendom",
                    "description": "Denne tilgangspakken gir fullmakter til tjenester knyttet til elektronisk tinglysing av rettigheter i eiendom.",
                    "isDelegable": true,
                    "isAssignable": true,
                    "isResourcePolicyAvailable": true,
                    "area": {"id": "536b317c-ef85-45d4-9b48-6511578e1952", "name": "Bygg, anlegg og eiendom", "packages": []},
                    "type": {"id": "8c216e2f-afdd-4234-9ba2-691c727bb33d", "name": "Organisasjon"},
                    "resources": null
                  }
                ]
              }
            ]
          },
          {
            "id": "baf3aad0-eee3-417d-9528-6f510ea8d49c",
            "name": "Vergemål",
            "type": "Person",
            "areas": [
              {
                "name": "Kartverket",
                "urn": "accesspackage:area:vergemal-kartverket",
                "packages": [
                  {
                    "id": "dceb5bae-8c42-48f0-a9cb-980e331d05f7",
                    "name": "Kartverket - Kjøp av eiendom",
                    "urn": "urn:altinn:accesspackage:vergemal-kartverket-kjop-eiendom",
                    "isDelegable": false,
                    "isAssignable": false,
                    "isResourcePolicyAvailable": true
                  }
                ]
              }
            ]
          }
        ]
    """.trimIndent()

    @Test
    fun `gives every package with its area and group, asking Altinn without a token`(): Unit = runBlocking {
        val packages = client { json(200, export) }.listAccessPackages()

        val expected = listOf(
            AccessPackage(
                id = "0195efb8-7c80-7642-b9b8-c748ee4fecd4",
                urn = "urn:altinn:accesspackage:tinglysing-eiendom",
                name = "Tinglysing eiendom",
                description = "Denne tilgangspakken gir fullmakter til tjenester knyttet til elektronisk tinglysing av rettigheter i eiendom.",
                area = AccessPackageArea("accesspackage:area:bygg_anlegg_og_eiendom", "Bygg, anlegg og eiendom", "Dette fullmaktsområdet omfatter tilgangspakker knyttet til bygg, anlegg og eiendom."),
                group = AccessPackageGroup("Bransje", "Organisasjon"),
                isDelegable = true,
                isAssignable = true,
                isResourcePolicyAvailable = true,
            ),
            AccessPackage(
                id = "dceb5bae-8c42-48f0-a9cb-980e331d05f7",
                urn = "urn:altinn:accesspackage:vergemal-kartverket-kjop-eiendom",
                name = "Kartverket - Kjøp av eiendom",
                description = null,
                area = AccessPackageArea("accesspackage:area:vergemal-kartverket", "Kartverket", null),
                group = AccessPackageGroup("Vergemål", "Person"),
                isDelegable = false,
                isAssignable = false,
                isResourcePolicyAvailable = true,
            ),
        )
        assertEquals(expected, packages)
        val request = sent.single()
        assertEquals("https://platform.tt02.altinn.no/accessmanagement/api/v1/meta/info/accesspackages/export", request.url.toString())
        assertNull(request.headers["Authorization"])
        assertEquals("nb-NO", request.headers["Accept-Language"])
    }

    @Test
    fun `reads a list Altinn gives as null as empty`(): Unit = runBlocking {
        val body = """
            [
              {"name": "Bransje", "areas": null},
              {"name": "Vergemål", "areas": [
                {"name": "Kartverket", "packages": null},
                {"name": "Kartverket", "packages": [{"id": "x", "name": "X", "urn": "urn:altinn:accesspackage:x",
                  "isDelegable": false, "isAssignable": false, "isResourcePolicyAvailable": true}]}
              ]}
            ]
        """.trimIndent()

        assertEquals(listOf("urn:altinn:accesspackage:x"), client { json(200, body) }.listAccessPackages().map { it.urn })
    }

    @Test
    fun `asks Altinn for each language by the tag Altinn knows`(): Unit = runBlocking {
        val client = client { json(200, "[]") }

        for (language in AltinnLanguage.entries) client.listAccessPackages(language)

        assertEquals(listOf("nb-NO", "nn-NO", "en-US"), sent.map { it.headers["Accept-Language"] })
    }

    @Test
    fun `gives no packages when Altinn answers 204`(): Unit = runBlocking {
        assertEquals(emptyList(), client { response(204, "application/json", "") }.listAccessPackages())
    }

    @Test
    fun `fails with Altinn's status and body when Altinn answers with an error`(): Unit = runBlocking {
        val e = assertFailsWith<AltinnException> { client { json(503, """{"title":"Service Unavailable"}""") }.listAccessPackages() }

        assertEquals(503, e.statusCode)
        assertEquals("""{"title":"Service Unavailable"}""", e.responseBody)
    }

    @Test
    fun `fails when a package lacks a field the client needs`(): Unit = runBlocking {
        val body = """[{"name":"Allment","areas":[{"name":"A","packages":[{"id":"x","name":"X","urn":"urn:altinn:accesspackage:x"}]}]}]"""

        val e = assertFailsWith<AltinnException> { client { json(200, body) }.listAccessPackages() }

        assertEquals(200, e.statusCode)
    }
}
