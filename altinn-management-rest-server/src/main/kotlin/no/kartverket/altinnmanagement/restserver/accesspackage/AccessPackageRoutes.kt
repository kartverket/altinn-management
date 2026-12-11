package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi
import no.kartverket.altinnmanagement.client.AccessManagementMetadataClient

@OptIn(ExperimentalKtorApi::class)
internal fun Route.accessPackages(client: AccessManagementMetadataClient) {
    get("/api/accesspackages") {
        val language = language(call.queryParameters.getAll("language"))
        call.respond(client.listAccessPackages(language).map(AccessPackage::from))
    }.describe(accessPackagesListOperation)
}
