package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.restserver.filtering.CLIENT_CERTIFICATE_HEADER
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFiltering
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFilteringClient
import no.kartverket.altinnmanagement.restserver.problem.ErrorResponse
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ProblemType
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import java.net.URI
import java.util.Base64

internal const val ALTINN_LISTS = "https://platform.tt02.altinn.no/resourceregistry/api/v1/access-lists/acme"

internal fun altinnList(id: String, name: String = "Kunder", description: String = "") =
    """{"urn":"urn:altinn:access-list:acme:$id","identifier":"$id","name":"$name","description":"$description","createdAt":"2026-11-20T10:15:30.123456+00:00","updatedAt":"2026-11-21T08:00:00+00:00"}"""

internal fun accessList(id: String, name: String = "Kunder", description: String = "") = AccessList(
    accessListId = id,
    urn = "urn:altinn:access-list:acme:$id",
    name = name,
    description = description,
    createdAt = "2026-11-20T10:15:30.123456+00:00",
    updatedAt = "2026-11-21T08:00:00+00:00",
)

/** Altinn's weak ETag for version [version] of a list, and the strong one this API gives for it. */
internal fun altinnETag(version: Int) = "W/${etag(version)}"

internal fun etag(version: Int) = "\"${Base64.getUrlEncoder().withoutPadding().encodeToString("""{"version":"$version"}""".encodeToByteArray())}\""

/** Altinn's answer with the list [body] at version [version]. */
internal fun taggedList(body: String, version: Int = 7) = response(200, "application/json", body, mapOf("ETag" to altinnETag(version)))

/** Altinn that answers every call with [status] and [body], and keeps what it was sent in [sent]. */
internal fun altinnAnswering(sent: MutableList<OutgoingRequest>, status: Int, body: String = "") = OutgoingHttpClient { request ->
    sent += request
    response(status, "application/json", body)
}

internal suspend fun HttpResponse.accessList(): AccessList = Json.decodeFromString(AccessList.serializer(), bodyAsText())

internal val accessListNotFound = ErrorResponse.of(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, "There is no access list with this id")

internal fun invalidId(field: String) = ErrorResponse.of(
    ProblemType.VALIDATION_ERROR,
    HttpStatusCode.BadRequest,
    errors = listOf(FieldError(field, ValidationCode.INVALID_FORMAT, "$field must be 4 or more of a-z, 0-9, _ and -")),
)

internal const val CERTIFICATE = "Hash=abc;Subject=\"\";URI=spiffe://cluster.local/ns/matrikkel/sa/matrikkel-api"

/** The filtering service, giving every caller the scopes of none and the resources in [resources]. */
internal fun filteringAllowing(resources: String) = ExternalFiltering(
    ExternalFilteringClient(
        URI("https://filtering.test/altinn"),
        OutgoingHttpClient { response(200, "application/json", """{"result":{"scopes":{"exact":[],"prefix":[]},"resources":$resources}}""") },
    ),
)

internal val missingClientCertificate = ErrorResponse.of(
    ProblemType.VALIDATION_ERROR,
    HttpStatusCode.BadRequest,
    errors = listOf(FieldError(CLIENT_CERTIFICATE_HEADER, ValidationCode.MISSING, "$CLIENT_CERTIFICATE_HEADER is required")),
)
