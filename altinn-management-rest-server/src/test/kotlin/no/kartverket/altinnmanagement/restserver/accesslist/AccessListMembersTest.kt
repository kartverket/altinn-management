package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.restserver.assertProblem
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.problem.invalidPageToken
import no.kartverket.altinnmanagement.restserver.testServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccessListMembersTest {

    private val sent = mutableListOf<OutgoingRequest>()

    private val noMembers = """{"links":{},"data":[]}"""

    private val invalidOrganisationNumber = ErrorResponse.of(
        ProblemType.VALIDATION_ERROR,
        HttpStatusCode.BadRequest,
        errors = listOf(FieldError("organisationNumber", ValidationCode.INVALID_FORMAT, "organisationNumber must be 9 digits")),
    )

    @Test
    fun `lists a page of members, leaving out the organisation number of a member that is not an organisation`() {
        val members = """{"links":{"next":"https://platform.tt02.altinn.no/members?token=eyJ2Ijo0Mn0"},"data":[
            {"id":"urn:altinn:party:uuid:a1","since":"2026-11-20T10:15:30+00:00","identifiers":{"urn:altinn:party:uuid":"a1","urn:altinn:party:id":1,"urn:altinn:organization:identifier-no":"991825827"}},
            {"id":"urn:altinn:party:uuid:b2","since":"2026-11-21T08:00:00+00:00","identifiers":{"urn:altinn:party:uuid":"b2","urn:altinn:party:id":2}}
        ]}"""
        testServer(altinnAnswering(sent, 200, members)) {
            val response = client.get("/api/accesslists/acme-liste/members?pageToken=eyJ2IjoxfQ")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(
                """{"members":[{"organisationNumber":"991825827","addedAt":"2026-11-20T10:15:30+00:00"},""" +
                    """{"addedAt":"2026-11-21T08:00:00+00:00"}],"nextPageToken":"eyJ2Ijo0Mn0"}""",
                response.bodyAsText(),
            )
            assertEquals(
                AccessListMemberPage(
                    listOf(AccessListMember("991825827", "2026-11-20T10:15:30+00:00"), AccessListMember(null, "2026-11-21T08:00:00+00:00")),
                    "eyJ2Ijo0Mn0",
                ),
                Json.decodeFromString(AccessListMemberPage.serializer(), response.bodyAsText()),
            )
            assertEquals("$ALTINN_LISTS/acme-liste/members?token=eyJ2IjoxfQ", sent.single().url.toString())
        }
    }

    @Test
    fun `leaves out nextPageToken on the last page`() = testServer(altinnAnswering(sent, 200, noMembers)) {
        assertEquals("""{"members":[]}""", client.get("/api/accesslists/acme-liste/members").bodyAsText())
    }

    @Test
    fun `gives 400 for a page token Altinn will not take, or one sent empty or twice`() = testServer(altinnAnswering(sent, 412)) {
        val rejected = ErrorResponse.of(ProblemType.VALIDATION_ERROR, HttpStatusCode.BadRequest, errors = listOf(invalidPageToken))
        client.get("/api/accesslists/acme-liste/members?pageToken=eyJ2IjoxfQ").assertProblem(rejected)

        val sentWrong = ErrorResponse.of(
            ProblemType.VALIDATION_ERROR,
            HttpStatusCode.BadRequest,
            errors = listOf(FieldError("pageToken", ValidationCode.INVALID_FORMAT, "pageToken must be sent once, and not be empty")),
        )
        client.get("/api/accesslists/acme-liste/members?pageToken=").assertProblem(sentWrong)
        client.get("/api/accesslists/acme-liste/members?pageToken=a&pageToken=b").assertProblem(sentWrong)
        assertEquals(1, sent.size, sent.toString())
    }

    @Test
    fun `gives 404 for the members of a list Acme does not have`() = testServer(altinnAnswering(sent, 404)) {
        client.get("/api/accesslists/acme-finnes-ikke/members").assertProblem(accessListNotFound)
    }

    @Test
    fun `adds the organisation in Altinn and answers 204`() = testServer(altinnAnswering(sent, 200, noMembers)) {
        val response = client.put("/api/accesslists/acme-liste/members/991825827")

        assertEquals(HttpStatusCode.NoContent, response.status)
        val request = sent.single()
        assertEquals(HttpMethod.POST, request.method)
        assertEquals("$ALTINN_LISTS/acme-liste/members", request.url.toString())
        assertEquals("""{"data":["urn:altinn:organization:identifier-no:991825827"]}""", request.body!!.decodeToString())
    }

    @Test
    fun `gives 404 when adding to a list Acme does not have`() = testServer(altinnAnswering(sent, 404)) {
        client.put("/api/accesslists/acme-finnes-ikke/members/991825827").assertProblem(accessListNotFound)
    }

    @Test
    fun `gives 400 when Altinn does not know the organisation`() {
        val unknown = """{"type":"urn:altinn:error:RR-00001","title":"One or more party references not found.","status":400,"code":"RR-00001"}"""
        testServer(altinnAnswering(sent, 400, unknown)) {
            client.put("/api/accesslists/acme-liste/members/991825827").assertProblem(
                ErrorResponse.of(ProblemType.UPSTREAM_REJECTED, HttpStatusCode.BadRequest, "Altinn does not know the organisation"),
            )
        }
    }

    @Test
    fun `removes the organisation in Altinn and answers 204`() = testServer(altinnAnswering(sent, 200, noMembers)) {
        val response = client.delete("/api/accesslists/acme-liste/members/991825827")

        assertEquals(HttpStatusCode.NoContent, response.status)
        val request = sent.single()
        assertEquals(HttpMethod.DELETE, request.method)
        assertEquals("$ALTINN_LISTS/acme-liste/members", request.url.toString())
        assertEquals("""{"data":["urn:altinn:organization:identifier-no:991825827"]}""", request.body!!.decodeToString())
    }

    @Test
    fun `gives 404 when removing from a list Acme does not have`() = testServer(altinnAnswering(sent, 404)) {
        client.delete("/api/accesslists/acme-finnes-ikke/members/991825827").assertProblem(accessListNotFound)
    }

    @Test
    fun `gives 400 for a list id or organisation number that is not valid, without asking Altinn`() = testServer(altinnAnswering(sent, 200)) {
        for (number in listOf("99182582", "9918258270", "99182582a", "٩٩١٨٢٥٨٢٧")) {
            client.put("/api/accesslists/acme-liste/members/$number").assertProblem(invalidOrganisationNumber)
            client.delete("/api/accesslists/acme-liste/members/$number").assertProblem(invalidOrganisationNumber)
        }
        client.put("/api/accesslists/ACME-LISTE/members/991825827").assertProblem(invalidId("id"))
        client.delete("/api/accesslists/ACME-LISTE/members/991825827").assertProblem(invalidId("id"))

        assertTrue(sent.isEmpty(), "Altinn was called: $sent")
    }
}
