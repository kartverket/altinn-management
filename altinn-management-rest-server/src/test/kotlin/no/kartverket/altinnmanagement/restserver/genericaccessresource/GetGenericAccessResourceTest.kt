package no.kartverket.altinnmanagement.restserver.genericaccessresource

import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.resourceJson
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.ContactPoint
import no.kartverket.altinnmanagement.restserver.Keyword
import no.kartverket.altinnmanagement.restserver.MultilingualText
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.etagOf
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFiltering
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFilteringClient
import no.kartverket.altinnmanagement.restserver.genericAccessResourceNotFound
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GetGenericAccessResourceTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val genericAccessResourceJson = resourceJson(resourceType = "GenericAccessResource")

    private fun altinn(status: Int = 200, body: String = genericAccessResourceJson) = OutgoingHttpClient { request ->
        sent += request
        response(status, "application/json; charset=utf-8", body)
    }

    private suspend fun HttpResponse.genericAccessResource(): GenericAccessResource =
        Json.decodeFromString(GenericAccessResource.serializer(), bodyAsText())

    @Test
    fun `answers with the GenericAccessResource in this API's model`() = testServer(altinn()) {
        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertEquals(
            GenericAccessResource(
                resourceId = "acme-matrikkel-brukernavn",
                title = MultilingualText(en = "Cadastre API", nb = "Matrikkel API", nn = "Matrikkel API"),
                description = MultilingualText(
                    en = "Machine-to-machine access to the Cadastre.",
                    nb = "Maskinell tilgang til Matrikkelen.",
                    nn = "Maskinell tilgang til Matrikkelen.",
                ),
                delegationDescription = MultilingualText(
                    en = "Allows a system provider to use the Matrikkel API on behalf of your organisation.",
                    nb = "Gir en systemleverandør rett til å bruke Matrikkel API på vegne av virksomheten din.",
                    nn = "Gir ein systemleverandør rett til å bruke Matrikkel API på vegner av verksemda di.",
                ),
                homepage = "https://example.com/matrikkel",
                contactPoints = listOf(
                    ContactPoint(category = "Customer service", email = "support@example.com", telephone = "", contactPage = ""),
                ),
                keywords = listOf(Keyword(word = "matrikkel", language = "nb"), Keyword(word = "cadastre", language = "en")),
                status = "Completed",
                delegable = true,
                visible = true,
                accessListMode = "Disabled",
            ),
            response.genericAccessResource(),
        )
    }

    @Test
    fun `asks Altinn for the resource with the id in the path, with a GET and without a token`() = testServer(altinn()) {
        client.get("/api/genericaccessresources/acme-matrikkel-brukernavn")

        val request = sent.single()
        assertEquals(HttpMethod.GET, request.method)
        assertEquals("https://platform.tt02.altinn.no/resourceregistry/api/v1/resource/acme-matrikkel-brukernavn", request.url.toString())
        assertEquals(mapOf("Accept" to "application/json"), request.headers)
    }

    @Test
    fun `has no scopes, also when the resource in Altinn has Maskinporten scopes`() = testServer(altinn()) {
        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn")
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject

        assertEquals(HttpStatusCode.OK, response.status)
        assertFalse("scopes" in body.keys, body.toString())
    }

    @Test
    fun `answers a withdrawn resource with its status`() = testServer(
        altinn(body = genericAccessResourceJson.replace("\"status\": \"Completed\"", "\"status\": \"Withdrawn\"").replace("\"visible\": true", "\"visible\": false")),
    ) {
        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn")

        assertEquals(HttpStatusCode.OK, response.status)
        val resource = response.genericAccessResource()
        assertEquals("Withdrawn", resource.status)
        assertEquals(false, resource.visible)
    }

    @Test
    fun `gives 404 when Altinn has no resource with the id`() = testServer(altinn(status = 404, body = """{"title":"Not Found","status":404}""")) {
        client.get("/api/genericaccessresources/acme-matrikkel-brukernavn").assertProblem(genericAccessResourceNotFound)
    }

    @Test
    fun `gives 400 for an id Altinn would not accept, without asking Altinn`() = testServer(altinn()) {
        for (id in listOf("abc", "Acme-matrikkel", "acme.matrikkel", "..", "..%2Fsearch", "acme%2Fx")) {
            client.get("/api/genericaccessresources/$id").assertProblem(
                ErrorResponse.of(
                    ProblemType.VALIDATION_ERROR,
                    HttpStatusCode.BadRequest,
                    errors = listOf(FieldError("id", ValidationCode.INVALID_FORMAT, "id must be 4 or more of a-z, 0-9, _ and -")),
                ),
            )
        }

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `neither asks the filtering service nor needs a client certificate`() = testServer(
        altinn(),
        filtering = ExternalFiltering(
            ExternalFilteringClient(
                URI("https://filtering.test/altinn"),
                OutgoingHttpClient { error("the filtering service was called: ${it.url}") },
            ),
        ),
    ) {
        assertEquals(HttpStatusCode.OK, client.get("/api/genericaccessresources/acme-matrikkel-brukernavn").status)
    }

    @Test
    fun `answers with an ETag that is a hash of the body`() = testServer(altinn()) {
        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn")

        assertEquals(
            etagOf(Json.decodeFromString(GenericAccessResource.serializer(), response.bodyAsText())),
            response.headers[HttpHeaders.ETag],
        )
    }
}
