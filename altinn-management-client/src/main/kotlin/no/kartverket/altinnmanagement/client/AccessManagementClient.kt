package no.kartverket.altinnmanagement.client

import kotlinx.serialization.builtins.ListSerializer
import no.kartverket.altinnmanagement.client.exception.AltinnException
import no.kartverket.altinnmanagement.client.http.Http
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import java.net.URI

/** Reads what Altinn's Access Management publishes about access packages. Altinn gives it to anyone, without a token. */
public class AccessManagementClient(
    platformBaseUrl: URI,
    private val httpClient: OutgoingHttpClient,
) {
    private val platformBaseUrl = platformBaseUrl.toString()

    /** Every access package in Altinn, with its area and group, in Norwegian Bokmål, in the order Altinn gives them. */
    public suspend fun listAccessPackages(): List<AccessPackage> {
        // Altinn only knows a language by its region, like nb-NO, and answers in Bokmål for one it does not know
        val headers = mapOf("Accept" to "application/json", "Accept-Language" to "nb-NO")
        val request = OutgoingRequest(HttpMethod.GET, Http.url(platformBaseUrl, EXPORT_PATH), headers)
        val response = Http.send(httpClient, request, TARGET, ::AltinnException)
        val body = response.body.decodeToString()
        // Altinn answers 204 when it has no packages
        if (response.statusCode == 204) return emptyList()
        if (response.statusCode != 200) throw AltinnException("$TARGET responded ${response.statusCode}", response.statusCode, body)
        return try {
            Http.json.decodeFromString(ListSerializer(AltinnAreaGroup.serializer()), body).toAccessPackages()
        } catch (e: IllegalArgumentException) {
            throw AltinnException("Failed to parse the access packages from $TARGET: ${e.message}", response.statusCode, body, e)
        }
    }

    internal companion object {
        const val EXPORT_PATH = "/accessmanagement/api/v1/meta/info/accesspackages/export"

        private const val TARGET = "Altinn Access Management"
    }
}
