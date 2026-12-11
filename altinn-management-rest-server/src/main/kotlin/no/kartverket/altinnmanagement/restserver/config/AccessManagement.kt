package no.kartverket.altinnmanagement.restserver.config

import no.kartverket.altinnmanagement.client.AccessManagementMetadataClient
import no.kartverket.altinnmanagement.client.AltinnEnvironment
import java.net.URI

internal fun accessManagementMetadataClient(config: AppConfig): AccessManagementMetadataClient =
    AccessManagementMetadataClient(accessManagementMetadataBaseUrl(config.altinnEnvironment), httpClient())

internal fun accessManagementMetadataBaseUrl(environment: AltinnEnvironmentSetting): URI = when (environment) {
    // Locally this reads TT02 instead of the mock, since Altinn gives access packages without a token
    AltinnEnvironmentSetting.LOCAL -> AltinnEnvironment.TT02.platformBaseUrl

    else -> environment.platformBaseUrl
}
