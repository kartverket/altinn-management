package no.kartverket.altinnmanagement.restserver.accesspackage

import no.kartverket.altinnmanagement.client.AltinnLanguage
import no.kartverket.altinnmanagement.restserver.InvalidRequestException
import no.kartverket.altinnmanagement.restserver.problem.FieldError
import no.kartverket.altinnmanagement.restserver.problem.ValidationCode

internal val accessPackageLanguages = mapOf(
    "nb" to AltinnLanguage.NB,
    "nn" to AltinnLanguage.NN,
    "en" to AltinnLanguage.EN,
)

/** The language in the query, or Bokmål when there is none. */
internal fun language(values: List<String>?): AltinnLanguage {
    if (values == null) return AltinnLanguage.NB
    return values.singleOrNull()?.let(accessPackageLanguages::get)
        ?: throw InvalidRequestException(listOf(invalidLanguage))
}

internal val invalidLanguage = FieldError("language", ValidationCode.INVALID_FORMAT, "language must be nb, nn or en, sent once")
