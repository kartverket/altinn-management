package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.utils.io.ExperimentalKtorApi
import no.kartverket.altinnmanagement.client.ResourceRegistryClient
import no.kartverket.altinnmanagement.restserver.clientCertificate
import no.kartverket.altinnmanagement.restserver.filtering.CLIENT_CERTIFICATE_HEADER
import no.kartverket.altinnmanagement.restserver.filtering.ExternalFiltering
import no.kartverket.altinnmanagement.restserver.filtering.allowedBy
import no.kartverket.altinnmanagement.restserver.problem.ConnectionNotFoundException
import no.kartverket.altinnmanagement.restserver.problem.ResourceNotFoundException
import no.kartverket.altinnmanagement.restserver.requireIfMatch
import no.kartverket.altinnmanagement.restserver.resourceId
import no.kartverket.altinnmanagement.restserver.respondWithETag

@OptIn(ExperimentalKtorApi::class)
internal fun Route.accessLists(client: ResourceRegistryClient, externalFiltering: ExternalFiltering) {
    get("/api/accesslists") {
        val resource = resource(call.queryParameters.getAll("resource"))
        val certificate = clientCertificate(call.request.headers[CLIENT_CERTIFICATE_HEADER], required = externalFiltering.isOn)
        val filter = externalFiltering.filterFor(certificate)
        val lists = if (resource == null) client.listAccessLists() else client.listAccessLists(resource)
        call.respond(lists.allowedBy(filter) { allows(it) }.map(AccessList::from))
    }.describe(accessListsListOperation)

    post("/api/accesslists") {
        val list = newAccessList(call.newAccessListRequest())
        val created = client.createAccessList(list.id, list.name, list.description)
        call.response.header(HttpHeaders.Location, "/api/accesslists/${list.id}")
        call.respond(HttpStatusCode.Created, AccessList.from(created))
    }.describe(accessListCreateOperation)

    get("/api/accesslists/{id}") {
        val list = client.getAccessList(call.pathParameters["id"]!!) ?: throw ResourceNotFoundException("access list")
        call.respondWithETag(AccessList.from(list.value), list.etag)
    }.describe(accessListGetOperation)

    put("/api/accesslists/{id}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val list = accessListContent(id, call.accessListRequest())
        val changed = client.updateAccessList(list.id, list.name, list.description, call.requireIfMatch())
            ?: throw ResourceNotFoundException("access list")
        call.respondWithETag(AccessList.from(changed.value), changed.etag)
    }.describe(accessListPutOperation)

    delete("/api/accesslists/{id}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val deleted = client.deleteAccessList(id) ?: throw ResourceNotFoundException("access list")
        call.respond(AccessList.from(deleted))
    }.describe(accessListDeleteOperation)

    get("/api/accesslists/{id}/members") {
        val pageToken = pageToken(call.queryParameters.getAll("pageToken"))
        val page = client.listAccessListMembers(call.pathParameters["id"]!!, pageToken) ?: throw ResourceNotFoundException("access list")
        call.respond(AccessListMemberPage.from(page))
    }.describe(accessListMembersListOperation)

    put("/api/accesslists/{id}/members/{organisationNumber}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val organisationNumber = organisationNumber("organisationNumber", call.pathParameters["organisationNumber"]!!)
        if (!client.addAccessListMember(id, organisationNumber)) throw ResourceNotFoundException("access list")
        call.respond(HttpStatusCode.NoContent)
    }.describe(accessListMemberAddOperation)

    delete("/api/accesslists/{id}/members/{organisationNumber}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val organisationNumber = organisationNumber("organisationNumber", call.pathParameters["organisationNumber"]!!)
        if (!client.removeAccessListMember(id, organisationNumber)) throw ResourceNotFoundException("access list")
        call.respond(HttpStatusCode.NoContent)
    }.describe(accessListMemberRemoveOperation)

    get("/api/accesslists/{id}/resources") {
        val certificate = clientCertificate(call.request.headers[CLIENT_CERTIFICATE_HEADER], required = externalFiltering.isOn)
        val filter = externalFiltering.filterFor(certificate)
        val connections = client.listAccessListConnections(call.pathParameters["id"]!!) ?: throw ResourceNotFoundException("access list")
        call.respond(connections.allowedBy(filter) { allows(it) }.map(AccessListConnection::from))
    }.describe(accessListConnectionsOperation)

    put("/api/accesslists/{id}/resources/{resourceId}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val resource = resourceId("resourceId", call.pathParameters["resourceId"]!!)
        val actions = call.accessListConnectionRequest().actions.orEmpty()
        val connection = client.connectAccessList(id, resource, actions) ?: throw ConnectionNotFoundException(NO_LIST_OR_RESOURCE)
        call.respond(AccessListConnection.from(connection))
    }.describe(accessListConnectOperation)

    delete("/api/accesslists/{id}/resources/{resourceId}") {
        val id = accessListId("id", call.pathParameters["id"]!!)
        val resource = resourceId("resourceId", call.pathParameters["resourceId"]!!)
        val connection = client.disconnectAccessList(id, resource) ?: throw ConnectionNotFoundException(NO_CONNECTION)
        call.respond(AccessListConnection.from(connection))
    }.describe(accessListDisconnectOperation)
}

internal const val NO_LIST_OR_RESOURCE = "There is no access list or resource with these ids"

internal const val NO_CONNECTION = "There is no access list with this id, or it is not connected to this resource"
