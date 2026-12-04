package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.server.application.ApplicationCall
import no.kartverket.altinnmanagement.client.ResourceId
import no.kartverket.altinnmanagement.restserver.InvalidRequestException
import no.kartverket.altinnmanagement.restserver.invalidResourceId
import no.kartverket.altinnmanagement.restserver.missing
import no.kartverket.altinnmanagement.restserver.pathIdErrors
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.resourceId
import no.kartverket.altinnmanagement.restserver.resourceIdOrNull
import no.kartverket.altinnmanagement.restserver.strictBody

/** A list as it is sent to Altinn, after the checks. */
internal data class AccessListFields(val id: String, val name: String, val description: String?)

/** The resource in the query, or null when there is none. */
internal fun resource(values: List<String>?): ResourceId? {
    if (values == null) return null
    val value = values.singleOrNull()
        ?: throw InvalidRequestException(listOf(FieldError("resource", ValidationCode.INVALID_FORMAT, "resource must be sent once")))
    return resourceId("resource", value)
}

/** The page token in the query, or null when there is none. */
internal fun pageToken(values: List<String>?): String? {
    if (values == null) return null
    return values.singleOrNull()?.takeIf { it.isNotEmpty() }
        ?: throw InvalidRequestException(listOf(FieldError("pageToken", ValidationCode.INVALID_FORMAT, "pageToken must be sent once, and not be empty")))
}

/**
 * Altinn takes any id for a list, but ours follow the rule for a resource's id, since the same prefixes give access to
 * both.
 */
internal fun accessListId(name: String, value: String): String = resourceId(name, value).value

internal fun newAccessList(body: NewAccessList): AccessListFields {
    val errors = buildList {
        when {
            body.accessListId.isNullOrBlank() -> add(missing("accessListId"))
            resourceIdOrNull(body.accessListId) == null -> add(invalidResourceId("accessListId"))
        }
        if (body.name.isNullOrBlank()) add(missing("name"))
    }
    if (errors.isNotEmpty()) throw InvalidRequestException(errors)
    return AccessListFields(body.accessListId!!, body.name!!, body.description)
}

internal fun accessListContent(id: String, body: AccessListRequest): AccessListFields {
    val errors = buildList {
        addAll(pathIdErrors("accessListId", id, body.accessListId))
        if (body.name.isNullOrBlank()) add(missing("name"))
    }
    if (errors.isNotEmpty()) throw InvalidRequestException(errors)
    return AccessListFields(id, body.name!!, body.description)
}

internal suspend fun ApplicationCall.newAccessListRequest(): NewAccessList = strictBody(NewAccessList.serializer())

internal suspend fun ApplicationCall.accessListRequest(): AccessListRequest = strictBody(AccessListRequest.serializer())

// Altinn checks only that there are 9 digits, not the check digit
internal fun organisationNumber(name: String, value: String): String =
    value.takeIf { it.length == 9 && it.all { c -> c in '0'..'9' } }
        ?: throw InvalidRequestException(listOf(FieldError(name, ValidationCode.INVALID_FORMAT, "$name must be 9 digits")))

internal suspend fun ApplicationCall.accessListConnectionRequest(): AccessListConnectionRequest =
    strictBody(AccessListConnectionRequest.serializer())
