package no.kartverket.altinnmanagement.restserver

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.AccessManagementMetadataClient
import no.kartverket.altinnmanagement.client.AltinnEnvironment
import no.kartverket.altinnmanagement.client.ResourceRegistryClient
import no.kartverket.altinnmanagement.client.auth.AccessToken
import no.kartverket.altinnmanagement.client.auth.AccessTokenProvider
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.support.testOwner
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFiltering
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import kotlin.test.assertEquals

internal fun testServer(
    altinn: OutgoingHttpClient = unexpectedCall,
    filtering: ExternalFiltering = noFiltering,
    accessTokenProvider: AccessTokenProvider = testAccessTokenProvider,
    block: suspend ApplicationTestBuilder.() -> Unit,
) = testApplication {
    application {
        module(
            testResourceRegistryClient(altinn, accessTokenProvider),
            testAccessManagementMetadataClient(altinn),
            filtering,
        )
    }
    block()
}

internal val noFiltering = ExternalFiltering(null)

internal const val TEST_TOKEN = "test-token"

private val testAccessTokenProvider = AccessTokenProvider { AccessToken.of(TEST_TOKEN) }

internal fun testResourceRegistryClient(
    httpClient: OutgoingHttpClient = unexpectedCall,
    accessTokenProvider: AccessTokenProvider = testAccessTokenProvider,
) = ResourceRegistryClient(AltinnEnvironment.TT02.platformBaseUrl, httpClient, testOwner, accessTokenProvider)

internal fun testAccessManagementMetadataClient(httpClient: OutgoingHttpClient = unexpectedCall) =
    AccessManagementMetadataClient(AltinnEnvironment.TT02.platformBaseUrl, httpClient)

private val unexpectedCall = OutgoingHttpClient { error("unexpected call to ${it.url}") }

internal suspend fun HttpResponse.errorResponse(): ErrorResponse =
    Json.decodeFromString(ErrorResponse.serializer(), bodyAsText())

internal suspend fun HttpResponse.assertProblem(expected: ErrorResponse) {
    assertEquals(expected.status, status.value)
    assertEquals(ContentType.Application.ProblemJson, contentType()?.withoutParameters())
    assertEquals(expected, errorResponse())
}

internal val maskinportenSchemaNotFound =
    ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, "There is no MaskinportenSchema with this id")

internal val genericAccessResourceNotFound =
    ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, "There is no GenericAccessResource with this id")

internal val upstreamError = ErrorResponse.of(ProblemType.UPSTREAM_ERROR, HttpStatusCode.BadGateway, "The call to Altinn failed")
