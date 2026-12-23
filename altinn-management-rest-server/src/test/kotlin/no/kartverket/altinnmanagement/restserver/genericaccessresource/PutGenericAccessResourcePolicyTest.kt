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
import io.ktor.server.testing.ApplicationTestBuilder
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.resourceJson
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.TEST_TOKEN
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.POLICY_EXISTS
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.REQUIRE_IF_MATCH_OR_NONE
import no.kartverket.altinnmanagement.restserver.problem.STALE_ETAG
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PutGenericAccessResourcePolicyTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val genericAccessResource = resourceJson("GenericAccessResource")

    /** Altinn with [resource], or none when it is null, whose policy is [policy], or none when it is null. */
    private fun altinn(resource: String? = genericAccessResource, policy: String? = null, status: Int = 201, body: String = "") =
        OutgoingHttpClient { request ->
            sent += request
            when {
                request.method != HttpMethod.GET -> response(status, "application/json; charset=utf-8", body)
                resource == null -> response(404, "application/problem+json", """{"status":404}""")
                !request.url.path.endsWith("/policy") -> response(200, "application/json; charset=utf-8", resource)
                policy == null -> response(404, "text/plain; charset=utf-8", "Unable to find requested policy")
                else -> response(200, "text/xml", policy)
            }
        }

    private val geonorge = """
        {
          "minimumAuthenticationLevel": { "endUser": 4, "organisation": 3 },
          "rules": [
            { "subjects": [["urn:altinn:accesspackage:eksplisitt"]], "actions": ["access"] },
            {
              "description": "Datasets",
              "subjects": [["urn:altinn:accesspackage:eksplisitt"]],
              "actions": ["download"],
              "subResources": [{ "urn:acme:geonorge": "dataset" }]
            }
          ]
        }
    """.trimIndent()

    private fun policyFor(subject: String) = """{"rules":[{"subjects":[["$subject"]],"actions":["read"]}]}"""

    // Sets the first policy unless the test says otherwise
    private suspend fun ApplicationTestBuilder.putPolicy(
        body: String = geonorge,
        id: String = "acme-matrikkel-brukernavn",
        ifMatch: String? = null,
        ifNoneMatch: String? = if (ifMatch == null) "*" else null,
    ) = client.put("/api/genericaccessresources/$id/policy") {
        contentType(ContentType.Application.Json)
        ifMatch?.let { header(HttpHeaders.IfMatch, it) }
        ifNoneMatch?.let { header(HttpHeaders.IfNoneMatch, it) }
        setBody(body)
    }

    private suspend fun ApplicationTestBuilder.currentPolicyETag(): String {
        val etag = client.get("/api/genericaccessresources/acme-matrikkel-brukernavn/policy").headers[HttpHeaders.ETag]!!
        sent.clear()
        return etag
    }

    private val notFound = ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, "There is no GenericAccessResource with this id")

    private fun validationError(vararg errors: FieldError) =
        ErrorResponse.of(ProblemType.VALIDATION_ERROR, HttpStatusCode.BadRequest, errors = errors.toList())

    private fun assertNothingWritten() = assertTrue(sent.all { it.method == HttpMethod.GET }, "Altinn got a write: $sent")

    @Test
    fun `answers 204 with no body`() = testServer(altinn()) {
        val response = putPolicy()

        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals("", response.bodyAsText())
    }

    @Test
    fun `puts the policy to Altinn as the form file policyFile, with an Altinn token`() = testServer(altinn()) {
        putPolicy()

        val request = sent.single { it.method != HttpMethod.GET }
        assertEquals(HttpMethod.PUT, request.method)
        assertEquals("https://platform.tt02.altinn.no/resourceregistry/api/v1/resource/acme-matrikkel-brukernavn/policy", request.url.toString())
        assertEquals(
            mapOf(
                "Authorization" to "Bearer $TEST_TOKEN",
                "Content-Type" to "multipart/form-data; boundary=AltinnManagementPolicyBoundary",
            ),
            request.headers,
        )
        assertTrue("name=\"policyFile\"" in request.body!!.decodeToString())
    }

    @Test
    fun `sends the rules, the sub-resources and the levels from the body`() = testServer(altinn()) {
        putPolicy()

        val policy = sent.single { it.method != HttpMethod.GET }.body!!.decodeToString()
        val value = """<xacml:AttributeValue DataType="http://www.w3.org/2001/XMLSchema#string">"""
        assertTrue("${value}eksplisitt</xacml:AttributeValue>" in policy, policy)
        assertTrue("${value}download</xacml:AttributeValue>" in policy, policy)
        assertTrue("${value}dataset</xacml:AttributeValue>" in policy, policy)
        assertTrue("""AttributeId="urn:acme:geonorge"""" in policy, policy)
        assertTrue("<xacml:Description>Datasets</xacml:Description>" in policy, policy)
        assertTrue("""Category="urn:altinn:minimum-authenticationlevel-org">""" in policy, policy)
    }

    @Test
    fun `sends a rule that denies, and a group of subjects that must all match`() = testServer(altinn()) {
        putPolicy(
            """
            {
              "rules": [
                { "subjects": [["urn:altinn:rolecode:lede", "urn:altinn:rolecode:dagl"]], "actions": ["read"] },
                { "subjects": [["urn:altinn:rolecode:revi"]], "actions": ["read"], "effect": "Deny" }
              ]
            }
            """.trimIndent(),
        )

        val policy = sent.single { it.method != HttpMethod.GET }.body!!.decodeToString()
        assertEquals(listOf("Permit", "Deny"), Regex("""Effect="(\w+)"""").findAll(policy).map { it.groupValues[1] }.toList())
        val group = policy.substringAfter("<xacml:AnyOf>").substringBefore("</xacml:AllOf>")
        assertTrue(">lede<" in group && ">dagl<" in group, policy)
    }

    @Test
    fun `gives 400 with every invalid field at once, without asking Altinn`() = testServer(altinn()) {
        val body = """
            {
              "rules": [
                { "subjects": [["urn:altinn:rolecode:dagl", "eksplisitt", "urn:altinn:access-list:sperreliste", "URN:Altinn:Access-List:acme:testliste"], []], "actions": [], "effect": "Allow" },
                { "actions": ["read", " "], "subResources": [{}, { "urn:acme:geonorge": " " }, { "urn:altinn:resource": "acme-annen" }] }
              ]
            }
        """.trimIndent()

        putPolicy(body).assertProblem(
            validationError(
                FieldError(
                    "rules[0].subjects[0][1]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[0].subjects[0][1] must be a URN, like urn:altinn:accesspackage:eksplisitt",
                ),
                FieldError(
                    "rules[0].subjects[0][2]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[0].subjects[0][2] must be one of the owner's access lists, as urn:altinn:access-list:acme:{list}, like " +
                        "urn:altinn:access-list:acme:testliste",
                ),
                FieldError(
                    "rules[0].subjects[0][3]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[0].subjects[0][3] must be one of the owner's access lists, as urn:altinn:access-list:acme:{list}, like " +
                        "urn:altinn:access-list:acme:testliste",
                ),
                FieldError("rules[0].subjects[1]", ValidationCode.MISSING, "rules[0].subjects[1] is required"),
                FieldError("rules[0].actions", ValidationCode.MISSING, "rules[0].actions is required"),
                FieldError("rules[0].effect", ValidationCode.INVALID_FORMAT, "rules[0].effect must be one of Permit, Deny"),
                FieldError("rules[1].subjects", ValidationCode.MISSING, "rules[1].subjects is required"),
                FieldError("rules[1].actions[1]", ValidationCode.INVALID_FORMAT, "rules[1].actions[1] must not be blank"),
                FieldError("rules[1].subResources[0]", ValidationCode.MISSING, "rules[1].subResources[0] is required"),
                FieldError(
                    "rules[1].subResources[1]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[1].subResources[1] must not have a blank attribute id or value",
                ),
                FieldError(
                    "rules[1].subResources[2]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[1].subResources[2] must not have urn:altinn:resource, which the rule already has",
                ),
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `sends an access list Acme owns`() = testServer(altinn()) {
        assertEquals(HttpStatusCode.NoContent, putPolicy(policyFor("urn:altinn:access-list:acme:testliste")).status)

        val policy = sent.single { it.method != HttpMethod.GET }.body!!.decodeToString()
        assertTrue(">acme:testliste</xacml:AttributeValue>" in policy, policy)
    }

    @Test
    fun `gives 400 for an access list another organisation owns, without asking Altinn`() = testServer(altinn()) {
        putPolicy(policyFor("urn:altinn:access-list:skd:sperreliste")).assertProblem(
            validationError(
                FieldError(
                    "rules[0].subjects[0][0]",
                    ValidationCode.INVALID_FORMAT,
                    "rules[0].subjects[0][0] must be one of the owner's access lists, as urn:altinn:access-list:acme:{list}, like " +
                        "urn:altinn:access-list:acme:testliste",
                ),
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 for a policy without rules, without asking Altinn`() = testServer(altinn()) {
        for (body in listOf("{}", """{"rules":[]}""")) {
            putPolicy(body).assertProblem(validationError(FieldError("rules", ValidationCode.MISSING, "rules is required")))
        }

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 for a body with a field this API does not have`() = testServer(altinn()) {
        putPolicy("""{"rules":[{"subjects":[["urn:altinn:rolecode:dagl"]],"actions":["read"],"condition":"weekdays"}]}""").assertProblem(
            ErrorResponse.of(
                ProblemType.MALFORMED_REQUEST,
                HttpStatusCode.BadRequest,
                "The body must be a JSON object with only this API's fields, each of the right type",
            ),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 400 when the id is not valid, without asking Altinn`() = testServer(altinn()) {
        putPolicy(id = "ACME-eksempel").assertProblem(
            validationError(FieldError("id", ValidationCode.INVALID_FORMAT, "id must be 4 or more of a-z, 0-9, _ and -")),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 404 when Altinn has no resource with the id, without writing to Altinn`() = testServer(altinn(resource = null)) {
        putPolicy().assertProblem(notFound)

        assertNothingWritten()
    }

    @Test
    fun `sets the first policy with If-None-Match star and answers with its ETag`() = testServer(altinn()) {
        val response = putPolicy()

        assertEquals(HttpStatusCode.NoContent, response.status)
        // That a GET right after gives the same ETag is tested in GetGenericAccessResourcePolicyTest, against stored XML
        val etag = response.headers[HttpHeaders.ETag]
        assertTrue(etag != null && Regex("^\"[A-Za-z0-9_-]{43}\"$").matches(etag), etag)
    }

    @Test
    fun `replaces a policy with its current ETag`() = testServer(altinn(policy = policyXml())) {
        assertEquals(HttpStatusCode.NoContent, putPolicy(ifMatch = currentPolicyETag()).status)

        assertEquals(1, sent.count { it.method == HttpMethod.PUT })
    }

    @Test
    fun `gives 428 with neither header, without asking Altinn`() = testServer(altinn()) {
        putPolicy(ifNoneMatch = null).assertProblem(
            ErrorResponse.of(ProblemType.PRECONDITION_REQUIRED, HttpStatusCode.PreconditionRequired, REQUIRE_IF_MATCH_OR_NONE),
        )

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }

    @Test
    fun `gives 412 with If-None-Match star when the resource has a policy, without writing`() = testServer(altinn(policy = policyXml())) {
        putPolicy().assertProblem(ErrorResponse.of(ProblemType.PRECONDITION_FAILED, HttpStatusCode.PreconditionFailed, POLICY_EXISTS))

        assertNothingWritten()
    }

    @Test
    fun `gives 412 with If-Match when the resource has no policy, without writing`() = testServer(altinn()) {
        putPolicy(ifMatch = "\"an-old-policy\"").assertProblem(stale)

        assertNothingWritten()
    }

    @Test
    fun `gives 412 for an ETag that is not current, without writing`() = testServer(altinn(policy = policyXml())) {
        putPolicy(ifMatch = "\"stale\"").assertProblem(stale)

        assertNothingWritten()
    }

    @Test
    fun `gives 404 and not 412 with If-Match when Altinn has no resource with the id`() = testServer(altinn(resource = null)) {
        putPolicy(ifMatch = "\"stale\"").assertProblem(notFound)

        assertNothingWritten()
    }

    @Test
    fun `replaces a policy this API cannot show with the ETag from the 502`() =
        testServer(altinn(policy = policyXml(effect = "NotApplicable"))) {
            assertEquals(HttpStatusCode.NoContent, putPolicy(ifMatch = currentPolicyETag()).status)

            assertEquals(1, sent.count { it.method == HttpMethod.PUT })
        }

    @Test
    fun `gives 412 for a stale ETag when this API cannot show the policy, without writing`() =
        testServer(altinn(policy = policyXml(effect = "NotApplicable"))) {
            putPolicy(ifMatch = "\"stale\"").assertProblem(stale)

            assertNothingWritten()
        }

    private val stale = ErrorResponse.of(ProblemType.PRECONDITION_FAILED, HttpStatusCode.PreconditionFailed, STALE_ETAG)
}
