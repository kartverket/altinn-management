package no.kartverket.altinnmanagement.restserver.genericaccessresource

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.resourceJson
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class GetGenericAccessResourcePolicyTest {

    private val sent = mutableListOf<OutgoingRequest>()

    // Keeps the policy it is given, as Altinn does, and answers 404 until it has one
    private fun altinn(resource: String? = resourceJson("GenericAccessResource"), policy: String? = null, policyStatus: Int = 200): OutgoingHttpClient {
        var stored = policy
        return OutgoingHttpClient { request ->
            sent += request
            val isPolicy = request.url.path.endsWith("/policy")
            when {
                resource == null -> response(404, "application/problem+json", """{"status":404}""")

                !isPolicy -> response(200, "application/json; charset=utf-8", resource)

                request.method == HttpMethod.PUT -> {
                    stored = request.body!!.decodeToString().substringAfter("\r\n\r\n").substringBeforeLast("\r\n--")
                    response(201, "", "")
                }

                policyStatus != 200 -> response(policyStatus, "text/plain", "boom")

                else -> stored?.let { response(200, "text/xml", it) } ?: response(404, "text/plain; charset=utf-8", "Unable to find requested policy")
            }
        }
    }

    private val geonorge = """
        {
          "minimumAuthenticationLevel": { "endUser": 4, "organisation": 3 },
          "rules": [
            { "subjects": [["urn:altinn:accesspackage:eksplisitt"]], "actions": ["access"], "effect": "Permit" },
            {
              "description": "Datasets",
              "subjects": [["urn:altinn:accesspackage:eksplisitt", "urn:altinn:rolecode:dagl"], ["urn:altinn:rolecode:lede"]],
              "actions": ["download"],
              "subResources": [{ "urn:acme:geonorge": "dataset" }],
              "effect": "Deny"
            }
          ]
        }
    """.trimIndent()

    private val notFound = ErrorResponse.of(
        ProblemType.NOT_FOUND,
        HttpStatusCode.NotFound,
        "There is no GenericAccessResource with this id, or it has no policy yet",
    )

    @Test
    fun `gives back the policy that was put`() = testServer(altinn()) {
        val put = client.put("/api/genericaccessresources/acme-matrikkel-brukernavn/policy") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.IfNoneMatch, "*")
            setBody(geonorge)
        }
        assertEquals(HttpStatusCode.NoContent, put.status)

        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(Json.parseToJsonElement(geonorge), Json.parseToJsonElement(response.bodyAsText()))
        assertNotNull(put.headers[HttpHeaders.ETag])
        assertEquals(put.headers[HttpHeaders.ETag], response.headers[HttpHeaders.ETag])
    }

    @Test
    fun `asks Altinn for the policy without a token`() = testServer(altinn(policy = policyXml())) {
        assertEquals(HttpStatusCode.OK, client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy").status)

        val request = sent.last()
        assertEquals("https://platform.tt02.altinn.no/resourceregistry/api/v1/resource/acme-matrikkel-brukernavn/policy", request.url.toString())
        assertEquals(mapOf("Accept" to "text/xml"), request.headers)
    }

    @Test
    fun `answers the levels as an empty object when the policy has none`() = testServer(altinn(policy = policyXml(levels = false))) {
        val body = Json.parseToJsonElement(client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy").bodyAsText())

        assertEquals(Json.parseToJsonElement("""{"minimumAuthenticationLevel":{},"rules":[{"subjects":[["urn:altinn:rolecode:dagl"]],"actions":["read"],"effect":"Permit"}]}"""), body)
    }

    @Test
    fun `shows an access list another organisation owns`() =
        testServer(altinn(policy = policyXml(levels = false, subject = "urn:altinn:access-list" to "skd:sperreliste"))) {
            val body = Json.parseToJsonElement(client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy").bodyAsText())

            val rule = """{"subjects":[["urn:altinn:access-list:skd:sperreliste"]],"actions":["read"],"effect":"Permit"}"""
            assertEquals(Json.parseToJsonElement("""{"minimumAuthenticationLevel":{},"rules":[$rule]}"""), body)
        }

    @Test
    fun `gives 404 when Altinn has no resource with the id`() = testServer(altinn(resource = null)) {
        client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy").assertProblem(notFound)
    }

    @Test
    fun `gives 400 when the id is not valid, without asking Altinn`() = testServer(altinn()) {
        client.get("/api/genericaccessresources/ACME-eksempel/policy").assertProblem(
            ErrorResponse.of(
                ProblemType.VALIDATION_ERROR,
                HttpStatusCode.BadRequest,
                errors = listOf(FieldError("id", ValidationCode.INVALID_FORMAT, "id must be 4 or more of a-z, 0-9, _ and -")),
            ),
        )

        assertEquals(emptyList(), sent)
    }

    @Test
    fun `gives 502 with an ETag when the policy has a part this API cannot show`() =
        testServer(altinn(policy = policyXml(effect = "NotApplicable"))) {
            val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy")

            response.assertProblem(ErrorResponse.of(ProblemType.UNSUPPORTED_POLICY, HttpStatusCode.BadGateway))
            assertNotNull(response.headers[HttpHeaders.ETag])
        }

    @Test
    fun `gives the ETag the put answered with, also for a rule with an empty description`() = testServer(altinn()) {
        val put = client.put("/api/genericaccessresources/acme-matrikkel-brukernavn/policy") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.IfNoneMatch, "*")
            setBody("""{"rules":[{"description":"","subjects":[["urn:altinn:rolecode:dagl"]],"actions":["read"]}]}""")
        }
        assertEquals(HttpStatusCode.NoContent, put.status)

        val response = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy")

        assertEquals(put.headers[HttpHeaders.ETag], response.headers[HttpHeaders.ETag])
    }
}
