package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import io.ktor.openapi.Operation
import io.ktor.openapi.Parameters
import io.ktor.openapi.ReferenceOr
import io.ktor.openapi.jsonSchema
import no.kartverket.altinnmanagement.restserver.badGateway
import no.kartverket.altinnmanagement.restserver.badRequest
import no.kartverket.altinnmanagement.restserver.clientCertificate
import no.kartverket.altinnmanagement.restserver.conflict
import no.kartverket.altinnmanagement.restserver.etag
import no.kartverket.altinnmanagement.restserver.example
import no.kartverket.altinnmanagement.restserver.filteringErrorExample
import no.kartverket.altinnmanagement.restserver.idPath
import no.kartverket.altinnmanagement.restserver.ifMatch
import no.kartverket.altinnmanagement.restserver.internalError
import no.kartverket.altinnmanagement.restserver.invalidIdExample
import no.kartverket.altinnmanagement.restserver.invalidResourceId
import no.kartverket.altinnmanagement.restserver.malformedBodyExample
import no.kartverket.altinnmanagement.restserver.missingClientCertificateExample
import no.kartverket.altinnmanagement.restserver.notFound
import no.kartverket.altinnmanagement.restserver.preconditionFailed
import no.kartverket.altinnmanagement.restserver.preconditionRequired
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode
import no.kartverket.altinnmanagement.restserver.problem.invalidPageToken
import no.kartverket.altinnmanagement.restserver.rejectedByAltinnExample
import no.kartverket.altinnmanagement.restserver.requestId
import no.kartverket.altinnmanagement.restserver.validationError
import no.kartverket.altinnmanagement.restserver.withRequiredNotNull

private val exampleAccessList = AccessList(
    accessListId = "acme-weather-customers",
    urn = "urn:altinn:access-list:acme:acme-weather-customers",
    name = "Weather API customers",
    description = "Organisations with an agreement to use the Weather API.",
    createdAt = "2026-11-20T10:15:30.123456+00:00",
    updatedAt = "2026-11-21T08:00:00.000000+00:00",
)

internal val accessListsListOperation: Operation.Builder.() -> Unit = {
    summary = "List the owner's access lists"
    description = "Gets the owner's access lists from Altinn, from every page Altinn gives, or with `resource`, only " +
        "the lists connected to that resource. When filtering is on, this API only returns the lists whose id is one " +
        "of the calling app's `exact` resource ids or starts with one of its prefixes for resources. This API reads " +
        "which app is calling from the `X-Forwarded-Client-Cert` header, which Istio usually sets."

    parameters {
        query("resource") {
            required = false
            description = "Only the lists connected to this resource, for example `acme-records-lookup`. It is a resource's " +
                "id: 4 or more of `a-z`, `0-9`, `_` and `-`. Send one resource, at most once."
            schema = JsonSchema(type = JsonType.STRING, pattern = "^[a-z0-9_-]{4,}$")
        }
        clientCertificate()
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "The owner's access lists, only those connected to `resource` when it is sent, and when " +
                "filtering is on, only those the calling app has access to. The list is empty if there are none."
            headers { requestId() }
            ContentType.Application.Json {
                schema = JsonSchema(type = JsonType.ARRAY, items = ReferenceOr.Value(jsonSchema<AccessList>()))
                example("AccessLists", listOf(exampleAccessList))
            }
        }

        badRequest(
            "`resource` is not a resource's id or is sent more than once, or filtering is on and the " +
                "`X-Forwarded-Client-Cert` header is missing, so this API cannot tell which app is calling.",
            "InvalidResource" to validationError(invalidResourceId("resource")),
            missingClientCertificateExample,
        )

        badGateway(
            "This API could not get an answer from Altinn, or from the service that says which " +
                "resources the calling app has access to. Your request did not cause it.",
            filteringErrorExample,
        )

        internalError()
    }
}

internal val accessListGetOperation: Operation.Builder.() -> Unit = {
    summary = "Get an access list"
    description = "Gets the owner's access list with this id from Altinn."

    parameters {
        path("id") {
            required = true
            description = "The list's id, for example `acme-weather-customers`. Altinn matches it exactly, case included."
            schema = JsonSchema(type = JsonType.STRING)
        }
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "The access list."
            headers {
                requestId()
                etag()
            }
            ContentType.Application.Json {
                schema = jsonSchema<AccessList>()
                example("AccessList", exampleAccessList)
            }
        }

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway("This API could not get an answer from Altinn. Your request did not cause it.")

        internalError()
    }
}

private val exampleNewAccessList = NewAccessList(
    accessListId = "acme-weather-customers",
    name = "Weather API customers",
    description = "Organisations with an agreement to use the Weather API.",
)

private val exampleAccessListRequest = AccessListRequest(
    name = "Weather API customers",
    description = "Organisations with an agreement to use the Weather API.",
)

private fun Parameters.Builder.accessListIdPath() {
    path("id") {
        required = true
        description = "The list's id: 4 or more of `a-z`, `0-9`, `_` and `-`, for example `acme-weather-customers`."
        schema = JsonSchema(type = JsonType.STRING, pattern = "^[a-z0-9_-]{4,}$")
    }
}

internal val accessListCreateOperation: Operation.Builder.() -> Unit = {
    summary = "Create an access list"
    description = "Creates an access list in Altinn, in the owner's name, with no members and connected to no " +
        "resource. This API checks the id and the name first, and Altinn checks the list again."

    parameters {
        requestId()
    }

    requestBody {
        required = true
        ContentType.Application.Json {
            schema = jsonSchema<NewAccessList>().withRequiredNotNull()
            example("NewAccessList", exampleNewAccessList)
        }
    }

    responses {
        HttpStatusCode.Created {
            description = "Altinn created the list. The body is the list as Altinn has it."
            headers {
                requestId()
                header(HttpHeaders.Location) {
                    description = "Where to get the new list from this API."
                    required = true
                    schema = JsonSchema(type = JsonType.STRING)
                }
            }
            ContentType.Application.Json {
                schema = jsonSchema<AccessList>()
                example("AccessList", exampleAccessList)
            }
        }

        badRequest(
            "The body cannot be read or has fields that are missing or invalid, or Altinn rejected the list. When " +
                "Altinn rejects it, `detail` has Altinn's reasons. The body must be UTF-8 JSON that gives each name once.",
            "ValidationError" to validationError(
                FieldError("accessListId", ValidationCode.INVALID_FORMAT, "accessListId must be 4 or more of a-z, 0-9, _ and -"),
                FieldError("name", ValidationCode.MISSING, "name is required"),
            ),
            malformedBodyExample("The body must be one JSON object, with no name given twice"),
        )

        conflict(
            "The owner already has an access list with this id in Altinn.",
            "Altinn already has an access list with this id",
        )

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it. Altinn may or may not have created the list.",
        )

        internalError()
    }
}

internal val accessListPutOperation: Operation.Builder.() -> Unit = {
    summary = "Change an access list"
    description = "Replaces the name and description of the owner's access list with this id in Altinn. Send both: " +
        "a description that is left out is emptied. The list's members and the resources it is connected to are kept " +
        "as they are. A list that does not exist gives `404`, and is not created. Send the `ETag` from " +
        "`GET /api/accesslists/{id}` in `If-Match`, so that a change someone else made since is not overwritten. The " +
        "`ETag` is Altinn's version of the list, which Altinn checks as it makes the change. It also changes when the " +
        "list's members or connected resources change."

    parameters {
        accessListIdPath()
        ifMatch()
        requestId()
    }

    requestBody {
        required = true
        ContentType.Application.Json {
            schema = jsonSchema<AccessListRequest>().withRequiredNotNull()
            example("AccessList", exampleAccessListRequest)
        }
    }

    responses {
        HttpStatusCode.OK {
            description = "The list as Altinn has it after the change."
            headers {
                requestId()
                etag()
            }
            ContentType.Application.Json {
                schema = jsonSchema<AccessList>()
                example("AccessList", exampleAccessList)
            }
        }

        badRequest(
            "The id or the body is not valid, the body could not be read, or Altinn rejected the list. When Altinn " +
                "rejects it, `detail` has Altinn's reasons. Nothing was changed. The body must be UTF-8 JSON that " +
                "gives each name once.",
            invalidIdExample,
            "MissingName" to validationError(FieldError("name", ValidationCode.MISSING, "name is required")),
            malformedBodyExample("The body must be a JSON object with only this API's fields, each of the right type"),
        )

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        preconditionFailed(
            "The list, its members or its connected resources have changed since you got the `ETag` in `If-Match`. " +
                "Nothing was changed. Get it again, make your change and send the new `ETag`.",
        )

        preconditionRequired("`If-Match` is missing or `*`. Nothing was changed.")

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the list may or may not have been changed.",
        )

        internalError()
    }
}

internal val accessListDeleteOperation: Operation.Builder.() -> Unit = {
    summary = "Delete an access list"
    description = "Deletes the owner's access list with this id from Altinn."

    parameters {
        accessListIdPath()
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "Altinn deleted the list. The body is the list as it was."
            headers { requestId() }
            ContentType.Application.Json {
                schema = jsonSchema<AccessList>()
                example("AccessList", exampleAccessList)
            }
        }

        badRequest("The id is not valid. Nothing was deleted.", invalidIdExample)

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the list may or may not have been deleted.",
        )

        internalError()
    }
}

private val exampleMember = AccessListMember(organisationNumber = "991825827", addedAt = "2026-11-20T10:15:30.123456+00:00")

private val invalidOrganisationNumberExample = "InvalidOrganisationNumber" to validationError(
    FieldError("organisationNumber", ValidationCode.INVALID_FORMAT, "organisationNumber must be 9 digits"),
)

private val unknownOrganisationExample = rejectedByAltinnExample("Altinn does not know the organisation")

private fun Parameters.Builder.organisationNumberPath() {
    path("organisationNumber") {
        required = true
        description = "The organisation's number: 9 digits, for example `991825827`."
        schema = JsonSchema(type = JsonType.STRING, pattern = "^[0-9]{9}$")
    }
}

internal val accessListMembersListOperation: Operation.Builder.() -> Unit = {
    summary = "List the members of an access list"
    description = "Gets one page of up to 100 members of the owner's access list with this id from Altinn. Send " +
        "`nextPageToken` from one page as `pageToken` to get the next."

    parameters {
        path("id") {
            required = true
            description = "The list's id, for example `acme-weather-customers`. Altinn matches it exactly, case included."
            schema = JsonSchema(type = JsonType.STRING)
        }
        query("pageToken") {
            required = false
            description = "The `nextPageToken` from the page before. Left out, the first page is given. Send it at most " +
                "once."
            schema = JsonSchema(type = JsonType.STRING)
        }
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "One page of the list's members."
            headers { requestId() }
            ContentType.Application.Json {
                schema = jsonSchema<AccessListMemberPage>()
                example("AccessListMemberPage", AccessListMemberPage(listOf(exampleMember), nextPageToken = "eyJ2IjoxLCJmIjoiYTEifQ"))
            }
        }

        badRequest(
            "`pageToken` is sent more than once or empty, Altinn cannot read it, or the list has changed since it was " +
                "given. Then start again without it.",
            "InvalidPageToken" to validationError(invalidPageToken),
        )

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway("This API could not get an answer from Altinn, or a token from Maskinporten. Your request did not cause it.")

        internalError()
    }
}

internal val accessListMemberAddOperation: Operation.Builder.() -> Unit = {
    summary = "Add an organisation to an access list"
    description = "Adds the organisation to the owner's access list with this id in Altinn. An organisation that " +
        "is already on the list gives the same answer."

    parameters {
        accessListIdPath()
        organisationNumberPath()
        requestId()
    }

    responses {
        HttpStatusCode.NoContent {
            description = "The organisation is on the list."
            headers { requestId() }
        }

        badRequest(
            "The id or the organisation number is not valid, or Altinn does not know the organisation. Nothing was " +
                "added.",
            invalidIdExample,
            invalidOrganisationNumberExample,
            unknownOrganisationExample,
        )

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the organisation may or may not have been added.",
        )

        internalError()
    }
}

internal val accessListMemberRemoveOperation: Operation.Builder.() -> Unit = {
    summary = "Remove an organisation from an access list"
    description = "Removes the organisation from the owner's access list with this id in Altinn. An organisation " +
        "that is not on the list gives the same answer."

    parameters {
        accessListIdPath()
        organisationNumberPath()
        requestId()
    }

    responses {
        HttpStatusCode.NoContent {
            description = "The organisation is not on the list."
            headers { requestId() }
        }

        badRequest(
            "The id or the organisation number is not valid, or Altinn does not know the organisation. Nothing was " +
                "removed.",
            invalidIdExample,
            invalidOrganisationNumberExample,
            unknownOrganisationExample,
        )

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the organisation may or may not have been removed.",
        )

        internalError()
    }
}

private val exampleConnection = AccessListConnection(
    resourceId = "acme-weather-api",
    actions = listOf("read"),
    createdAt = "2026-11-20T10:15:30.123456+00:00",
    updatedAt = "2026-11-21T08:00:00.000000+00:00",
)

private val invalidResourceIdExample = "InvalidResourceId" to validationError(invalidResourceId("resourceId"))

internal val accessListConnectionsOperation: Operation.Builder.() -> Unit = {
    summary = "List the resources an access list is connected to"
    description = "Gets the resources the owner's access list with this id is connected to, from every page Altinn " +
        "gives, with the actions each connection is for. When filtering is on, this API only returns the connections " +
        "to resources the calling app has access to, by the resource's id. Unlike the lists of resources, it does not " +
        "check the resources' scopes. This API reads which app is calling from the `X-Forwarded-Client-Cert` header, " +
        "which Istio usually sets."

    parameters {
        path("id") {
            required = true
            description = "The list's id, for example `acme-weather-customers`. Altinn matches it exactly, case included."
            schema = JsonSchema(type = JsonType.STRING)
        }
        clientCertificate()
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "The list's connections, and when filtering is on, only those to resources the calling app " +
                "has access to. Empty if there are none."
            headers { requestId() }
            ContentType.Application.Json {
                schema = JsonSchema(type = JsonType.ARRAY, items = ReferenceOr.Value(jsonSchema<AccessListConnection>()))
                example("AccessListConnections", listOf(exampleConnection))
            }
        }

        badRequest(
            "Filtering is on and the `X-Forwarded-Client-Cert` header is missing, so this API cannot tell which app " +
                "is calling.",
            missingClientCertificateExample,
        )

        notFound("The owner has no access list with this id in Altinn.", "There is no access list with this id")

        badGateway(
            "This API could not get an answer from Altinn, a token from Maskinporten, or an answer from the service " +
                "that says which resources the calling app has access to. Your request did not cause it.",
            filteringErrorExample,
        )

        internalError()
    }
}

internal val accessListConnectOperation: Operation.Builder.() -> Unit = {
    summary = "Connect an access list to a resource"
    description = "Connects the owner's access list with this id to a resource of the owner's, a MaskinportenSchema or " +
        "a GenericAccessResource, for the actions sent, or for every action when none are sent. A connection that is " +
        "there already gets the actions sent in place of its own. The connection only counts when the resource's " +
        "access list mode is `Enabled`."

    parameters {
        accessListIdPath()
        idPath("acme-weather-api", name = "resourceId")
        requestId()
    }

    requestBody {
        required = true
        ContentType.Application.Json {
            schema = jsonSchema<AccessListConnectionRequest>()
            example("SomeActions", AccessListConnectionRequest(actions = listOf("read")))
            example("EveryAction", AccessListConnectionRequest())
        }
    }

    responses {
        HttpStatusCode.OK {
            description = "The connection as Altinn has it after the change."
            headers { requestId() }
            ContentType.Application.Json {
                schema = jsonSchema<AccessListConnection>()
                example("AccessListConnection", exampleConnection)
            }
        }

        badRequest(
            "An id or the body is not valid, the body could not be read, or Altinn rejected the connection. When " +
                "Altinn rejects it, `detail` has Altinn's reasons. Nothing was changed. The body must be UTF-8 JSON " +
                "that gives each name once.",
            invalidIdExample,
            invalidResourceIdExample,
            malformedBodyExample("The body must be a JSON object with only this API's fields, each of the right type"),
        )

        notFound(
            "The owner has no access list with this id, or no resource with this id, in Altinn. A resource of " +
                "another organisation's counts as none.",
            NO_LIST_OR_RESOURCE,
        )

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the connection may or may not have been changed.",
        )

        internalError()
    }
}

internal val accessListDisconnectOperation: Operation.Builder.() -> Unit = {
    summary = "Disconnect an access list from a resource"
    description = "Removes the connection between the owner's access list with this id and the resource."

    parameters {
        accessListIdPath()
        idPath("acme-weather-api", name = "resourceId")
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "Altinn removed the connection. The body is the connection as it was."
            headers { requestId() }
            ContentType.Application.Json {
                schema = jsonSchema<AccessListConnection>()
                example("AccessListConnection", exampleConnection)
            }
        }

        badRequest("An id is not valid. Nothing was changed.", invalidIdExample, invalidResourceIdExample)

        notFound("The owner has no access list with this id in Altinn, or it is not connected to the resource.", NO_CONNECTION)

        badGateway(
            "This API could not get an answer from Altinn, or a token from Maskinporten. Your request " +
                "did not cause it, and the connection may or may not have been removed.",
        )

        internalError()
    }
}
