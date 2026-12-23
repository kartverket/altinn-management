package no.kartverket.altinnmanagement.restserver.maskinportenschema

import io.ktor.client.request.get
import io.ktor.client.request.header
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
import no.kartverket.altinnmanagement.restserver.maskinportenSchemaNotFound
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import no.kartverket.altinnmanagement.restserver.upstreamError
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GetMaskinportenSchemaTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private fun altinn(status: Int = 200, body: String = resourceJson()) = OutgoingHttpClient { request ->
        sent += request
        response(status, "application/json; charset=utf-8", body)
    }

    private suspend fun HttpResponse.maskinportenSchema(): MaskinportenSchema =
        Json.decodeFromString(MaskinportenSchema.serializer(), bodyAsText())

    @Test
    fun `answers with the MaskinportenSchema in this API's model`() = testServer(altinn()) {
        val response = client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertEquals(
            MaskinportenSchema(
                resourceId = "acme-matrikkel-brukernavn",
                scopes = listOf("acme:matrikkel:brukernavn"),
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
            response.maskinportenSchema(),
        )
    }

    @Test
    fun `answers with JSON also when the caller asks for another type`() = testServer(altinn()) {
        val response = client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn") {
            header(HttpHeaders.Accept, "application/xml")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertEquals("acme-matrikkel-brukernavn", response.maskinportenSchema().resourceId)
    }

    @Test
    fun `asks Altinn for the resource with the id in the path, with a GET and without a token`() = testServer(altinn()) {
        client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn")

        val request = sent.single()
        assertEquals(HttpMethod.GET, request.method)
        assertEquals("https://platform.tt02.altinn.no/resourceregistry/api/v1/resource/acme-matrikkel-brukernavn", request.url.toString())
        assertEquals(mapOf("Accept" to "application/json"), request.headers)
    }

    @Test
    fun `passes on Altinn's values as they are, also those writes through this API would not accept`() =
        testServer(altinn(body = resourceJson().replace("\"contactPage\": \"\"", "\"contactPage\": \"skip.kartverket.no\""))) {
            val body = Json.parseToJsonElement(client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn").bodyAsText()).jsonObject

            assertEquals(
                """[{"category":"Customer service","email":"support@example.com","telephone":"","contactPage":"skip.kartverket.no"}]""",
                body["contactPoints"].toString(),
            )
        }

    @Test
    fun `leaves out the fields the resource does not have`() =
        testServer(
            altinn(
                body = """
                    {"identifier":"acme-matrikkel-brukernavn","title":{"nb":"Matrikkel API"},"resourceType":"MaskinportenSchema",
                     "hasCompetentAuthority":{"organization":"999999999"}}
                """,
            ),
        ) {
            val body = Json.parseToJsonElement(client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn").bodyAsText()).jsonObject

            assertEquals(
                setOf("resourceId", "title"),
                body.keys,
            )
            assertEquals("""{"nb":"Matrikkel API"}""", body["title"].toString())
        }

    @Test
    fun `gives 404 when Altinn has no resource with the id`() = testServer(altinn(status = 404, body = """{"title":"Not Found","status":404}""")) {
        client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn").assertProblem(maskinportenSchemaNotFound)
    }

    @Test
    fun `gives 400 for an id Altinn would not accept, without asking Altinn`() = testServer(altinn()) {
        for (id in listOf("abc", "Acme-matrikkel", "acme.matrikkel", "..", "..%2Fsearch", "acme%2Fx")) {
            client.get("/api/maskinportenschemas/$id").assertProblem(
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
    fun `gives 502 when Altinn answers with an error`() = testServer(altinn(status = 500, body = "boom")) {
        client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn").assertProblem(upstreamError)
    }

    @Test
    fun `gives 502 when Altinn cannot be reached`() = testServer({ throw IOException("Connection refused") }) {
        val response = client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn")

        response.assertProblem(upstreamError)
        assertFalse("Connection refused" in response.bodyAsText())
    }

    @Test
    fun `answers with an ETag that is a hash of the body`() = testServer(altinn()) {
        val response = client.get("/api/maskinportenschemas/acme-matrikkel-brukernavn")

        assertEquals(etagOf(response.maskinportenSchema()), response.headers[HttpHeaders.ETag])
    }
}
