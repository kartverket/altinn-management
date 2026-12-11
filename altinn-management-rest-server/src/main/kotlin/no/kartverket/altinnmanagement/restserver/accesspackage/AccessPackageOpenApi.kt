package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.GenericElement
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import io.ktor.openapi.Operation
import io.ktor.openapi.ReferenceOr
import io.ktor.openapi.jsonSchema
import no.kartverket.altinnmanagement.restserver.badGateway
import no.kartverket.altinnmanagement.restserver.badRequest
import no.kartverket.altinnmanagement.restserver.example
import no.kartverket.altinnmanagement.restserver.internalError
import no.kartverket.altinnmanagement.restserver.requestId
import no.kartverket.altinnmanagement.restserver.validationError

private val exampleAccessPackage = AccessPackage(
    id = "0195efb8-7c80-7642-b9b8-c748ee4fecd4",
    urn = "urn:altinn:accesspackage:tinglysing-eiendom",
    name = "Tinglysing eiendom",
    description = "Denne tilgangspakken gir fullmakter til tjenester knyttet til elektronisk tinglysing av rettigheter i eiendom.",
    area = AccessPackageArea(
        urn = "accesspackage:area:bygg_anlegg_og_eiendom",
        name = "Bygg, anlegg og eiendom",
        description = "Dette fullmaktsområdet omfatter tilgangspakker knyttet til bygg, anlegg og eiendom.",
    ),
    group = AccessPackageGroup(name = "Bransje", type = "Organisasjon"),
    isDelegable = true,
    isAssignable = true,
    isResourcePolicyAvailable = true,
)

internal val accessPackagesListOperation: Operation.Builder.() -> Unit = {
    summary = "List Altinn's access packages"
    description = "Gets every access package from Altinn, with its area and group, in Norwegian Bokmål or in `language`. The packages are " +
        "Altinn's, not Kartverket's, so filtering does not apply. Use a package's `urn` as a subject in a policy when " +
        "`isResourcePolicyAvailable` is true."

    parameters {
        query("language") {
            required = false
            description = "The language of the names and descriptions: `nb` for Norwegian Bokmål, `nn` for Norwegian " +
                "Nynorsk or `en` for English. Bokmål when left out. Send it at most once."
            schema = JsonSchema(type = JsonType.STRING, enum = accessPackageLanguages.keys.map(::GenericElement))
        }
        requestId()
    }

    responses {
        HttpStatusCode.OK {
            description = "Every access package in Altinn. The list is empty if Altinn has none."
            headers { requestId() }
            ContentType.Application.Json {
                schema = JsonSchema(type = JsonType.ARRAY, items = ReferenceOr.Value(jsonSchema<AccessPackage>()))
                example("AccessPackages", listOf(exampleAccessPackage))
            }
        }

        badRequest(
            "`language` is not `nb`, `nn` or `en`, or is sent more than once.",
            "InvalidLanguage" to validationError(invalidLanguage),
        )

        badGateway("This API could not get an answer from Altinn. Your request did not cause it.")

        internalError()
    }
}
