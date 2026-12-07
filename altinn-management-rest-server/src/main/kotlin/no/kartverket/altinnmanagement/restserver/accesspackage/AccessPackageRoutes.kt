package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi
import no.kartverket.altinnmanagement.client.AccessManagementClient

@OptIn(ExperimentalKtorApi::class)
internal fun Route.accessPackages(client: AccessManagementClient) {
    get("/api/accesspackages") {
        call.respond(client.listAccessPackages().map(AccessPackage::from))
    }.describe(accessPackagesListOperation)
}
