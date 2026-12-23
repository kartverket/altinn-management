package no.kartverket.altinnmanagement.restserver.problem

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPagesConfig
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import kotlinx.serialization.json.Json
import no.kartverket.altinnmanagement.client.exception.AccessListAlreadyExistsException
import no.kartverket.altinnmanagement.client.exception.AccessListChangedException
import no.kartverket.altinnmanagement.client.exception.AltinnManagementException
import no.kartverket.altinnmanagement.client.exception.AltinnRejectedException
import no.kartverket.altinnmanagement.client.exception.InvalidPageTokenException
import no.kartverket.altinnmanagement.client.exception.ResourceAlreadyExistsException
import no.kartverket.altinnmanagement.client.exception.ResourceNotWithdrawnException
import no.kartverket.altinnmanagement.client.exception.UnknownOrganisationException
import no.kartverket.altinnmanagement.client.exception.UnsupportedPolicyException
import no.kartverket.altinnmanagement.restserver.InvalidRequestException
import no.kartverket.altinnmanagement.restserver.MalformedRequestException
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFilteringException

internal class ResourceNotFoundException(resourceType: String) : RuntimeException("There is no $resourceType with this id")

internal class PolicyNotFoundException : RuntimeException("There is no GenericAccessResource with this id, or it has no policy yet")

internal val invalidPageToken = FieldError(
    "pageToken",
    ValidationCode.INVALID_FORMAT,
    "pageToken is not valid, or the list has changed since it was given. Start again without it",
)

internal class ConnectionNotFoundException(detail: String) : RuntimeException(detail)

internal const val REQUIRE_IF_MATCH = "Send If-Match with the ETag from GET on this path"

internal const val REQUIRE_IF_MATCH_OR_NONE =
    "Send If-Match with the ETag from GET on this path, or If-None-Match: * when the resource has no policy yet"

internal const val STALE_ETAG = "It has changed since you got it. Get it again, make your change and send the new ETag"

internal const val POLICY_EXISTS = "The resource already has a policy. Get it and send its ETag in If-Match"

internal class PreconditionRequiredException(detail: String) : RuntimeException(detail)

internal class PreconditionFailedException(detail: String = STALE_ETAG) : RuntimeException(detail)

internal fun StatusPagesConfig.errorResponses() {
    exception<BadRequestException> { call, cause ->
        val causes = generateSequence<Throwable>(cause) { it.cause }.joinToString(" caused by ") { it.javaClass.name }
        call.application.log.warn("Malformed request: $causes")
        call.respondProblem(ProblemType.MALFORMED_REQUEST, HttpStatusCode.BadRequest)
    }
    exception<InvalidRequestException> { call, cause ->
        call.respondProblem(ProblemType.VALIDATION_ERROR, HttpStatusCode.BadRequest, errors = cause.errors)
    }
    exception<MalformedRequestException> { call, cause ->
        call.respondProblem(ProblemType.MALFORMED_REQUEST, HttpStatusCode.BadRequest, cause.message)
    }
    exception<ResourceNotFoundException> { call, cause ->
        call.respondProblem(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, cause.message)
    }
    exception<PolicyNotFoundException> { call, cause ->
        call.respondProblem(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, cause.message)
    }
    exception<ConnectionNotFoundException> { call, cause ->
        call.respondProblem(ProblemType.NOT_FOUND, HttpStatusCode.NotFound, cause.message)
    }
    exception<PreconditionRequiredException> { call, cause ->
        call.respondProblem(ProblemType.PRECONDITION_REQUIRED, HttpStatusCode.PreconditionRequired, cause.message)
    }
    exception<PreconditionFailedException> { call, cause ->
        call.respondProblem(ProblemType.PRECONDITION_FAILED, HttpStatusCode.PreconditionFailed, cause.message)
    }
    exception<AccessListChangedException> { call, _ ->
        call.respondProblem(ProblemType.PRECONDITION_FAILED, HttpStatusCode.PreconditionFailed, STALE_ETAG)
    }
    exception<ResourceAlreadyExistsException> { call, _ ->
        call.respondProblem(ProblemType.CONFLICT, HttpStatusCode.Conflict, "Altinn already has a resource with this id")
    }
    exception<AccessListAlreadyExistsException> { call, _ ->
        call.respondProblem(ProblemType.CONFLICT, HttpStatusCode.Conflict, "Altinn already has an access list with this id")
    }
    exception<ResourceNotWithdrawnException> { call, _ ->
        call.respondProblem(ProblemType.CONFLICT, HttpStatusCode.Conflict, "The resource is not withdrawn")
    }
    exception<AltinnRejectedException> { call, cause ->
        call.application.log.warn("Altinn rejected the change: statusCode=${cause.statusCode}")
        val reasons = cause.reasons.joinToString("; ")
        call.respondProblem(
            ProblemType.UPSTREAM_REJECTED,
            HttpStatusCode.BadRequest,
            if (reasons.isEmpty()) "Altinn rejected the change" else "Altinn rejected the change: $reasons",
        )
    }
    exception<UnknownOrganisationException> { call, _ ->
        call.respondProblem(
            ProblemType.UPSTREAM_REJECTED,
            HttpStatusCode.BadRequest,
            "Altinn does not know the organisation",
        )
    }
    exception<InvalidPageTokenException> { call, _ ->
        call.respondProblem(
            ProblemType.VALIDATION_ERROR,
            HttpStatusCode.BadRequest,
            errors = listOf(invalidPageToken),
        )
    }
    exception<UnsupportedPolicyException> { call, cause ->
        call.application.log.warn(cause.message, cause)
        call.response.header(HttpHeaders.ETag, cause.etag)
        call.respondProblem(ProblemType.UNSUPPORTED_POLICY, HttpStatusCode.BadGateway)
    }
    exception<AltinnManagementException> { call, cause ->
        call.application.log.error("Call to Maskinporten or Altinn failed: statusCode=${cause.statusCode}", cause)
        call.respondProblem(ProblemType.UPSTREAM_ERROR, HttpStatusCode.BadGateway, "The call to Altinn failed")
    }
    exception<ExternalFilteringException> { call, cause ->
        call.application.log.error("Call to the filtering service failed", cause)
        call.respondProblem(ProblemType.UPSTREAM_ERROR, HttpStatusCode.BadGateway, "The call to the filtering service failed")
    }
    exception<Throwable> { call, cause ->
        call.application.log.error("Unhandled exception", cause)
        call.respondProblem(ProblemType.INTERNAL_ERROR, HttpStatusCode.InternalServerError)
    }
    status(HttpStatusCode.NotFound) { call, status ->
        call.respondProblem(ProblemType.NOT_FOUND, status, "There is no endpoint at this path")
    }
    status(HttpStatusCode.MethodNotAllowed) { call, status ->
        call.respondProblem(ProblemType.METHOD_NOT_ALLOWED, status, "The endpoint at this path does not accept this method")
    }
}

private suspend fun ApplicationCall.respondProblem(
    type: ProblemType,
    status: HttpStatusCode,
    detail: String? = null,
    errors: List<FieldError>? = null,
) = respondText(
    Json.encodeToString(ErrorResponse.serializer(), ErrorResponse.of(type, status, detail, errors)),
    ContentType.Application.ProblemJson,
    status,
)
