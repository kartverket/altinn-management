package no.kartverket.altinnmanagement.restserver

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.restserver.problem.PreconditionFailedException
import no.kartverket.altinnmanagement.restserver.problem.PreconditionRequiredException
import no.kartverket.altinnmanagement.restserver.problem.REQUIRE_IF_MATCH
import no.kartverket.altinnmanagement.restserver.problem.REQUIRE_IF_MATCH_OR_NONE
import java.security.MessageDigest
import java.util.Base64

/**
 * A strong ETag for [value] as this API shows it: the SHA-256 of its JSON. It is for objects Altinn gives no ETag for,
 * so a change made between the check and the write is not caught. An access list has Altinn's own ETag instead, and a
 * policy has one from the client, of the file in Altinn.
 */
internal inline fun <reified T> etagOf(value: T): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(Json.encodeToString(value).encodeToByteArray())
    return "\"${Base64.getUrlEncoder().withoutPadding().encodeToString(digest)}\""
}

/** Throws unless [ifMatch] is the ETag of [current], so that a PUT does not overwrite a change it has not seen. */
internal inline fun <reified T> checkIfMatch(ifMatch: String, current: T) {
    if (ifMatch != etagOf(current)) throw PreconditionFailedException()
}

// `*` would let a caller skip the check that If-Match is required for
internal fun ifMatch(header: String?): String =
    header?.trim()?.takeIf { it.isNotEmpty() && it != "*" } ?: throw PreconditionRequiredException(REQUIRE_IF_MATCH)

/** The ETag in `If-Match`, or null for `If-None-Match: *`, which a resource without a policy needs, since it has no ETag. */
internal fun policyIfMatch(ifMatch: String?, ifNoneMatch: String?): String? {
    val etag = ifMatch?.trim().orEmpty()
    return when {
        etag.isNotEmpty() && etag != "*" -> etag
        etag.isEmpty() && ifNoneMatch?.trim() == "*" -> null
        else -> throw PreconditionRequiredException(REQUIRE_IF_MATCH_OR_NONE)
    }
}

internal fun ApplicationCall.requireIfMatch(): String = ifMatch(request.headers[HttpHeaders.IfMatch])

internal fun ApplicationCall.requirePolicyIfMatch(): String? =
    policyIfMatch(request.headers[HttpHeaders.IfMatch], request.headers[HttpHeaders.IfNoneMatch])

internal suspend inline fun <reified T : Any> ApplicationCall.respondWithETag(value: T, etag: String = etagOf(value)) {
    response.header(HttpHeaders.ETag, etag)
    respond(value)
}
