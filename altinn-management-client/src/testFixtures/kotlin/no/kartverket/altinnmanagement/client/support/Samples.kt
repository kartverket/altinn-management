package no.kartverket.altinnmanagement.client.support

import no.kartverket.altinnmanagement.client.ResourceOwner

/** The organisation the samples belong to. */
public val testOwner: ResourceOwner = ResourceOwner(organisationNumber = "999999999", orgCode = "acme")

public fun resourceJson(resourceType: String = "MaskinportenSchema"): String = """
    {
      "identifier": "acme-matrikkel-brukernavn",
      "version": "v1.0",
      "createdAt": "2026-10-14T07:26:00.171396+00:00",
      "updatedAt": "2026-10-14T07:26:00.171396+00:00",
      "title": { "en": "Cadastre API", "nb": "Matrikkel API", "nn": "Matrikkel API" },
      "description": {
        "en": "Machine-to-machine access to the Cadastre.",
        "nb": "Maskinell tilgang til Matrikkelen.",
        "nn": "Maskinell tilgang til Matrikkelen."
      },
      "rightDescription": {
        "en": "Allows a system provider to use the Matrikkel API on behalf of your organisation.",
        "nb": "Gir en systemleverandør rett til å bruke Matrikkel API på vegne av virksomheten din.",
        "nn": "Gir ein systemleverandør rett til å bruke Matrikkel API på vegner av verksemda di."
      },
      "homepage": "https://example.com/matrikkel",
      "status": "Completed",
      "contactPoints": [
        { "category": "Customer service", "email": "support@example.com", "telephone": "", "contactPage": "" }
      ],
      "resourceReferences": [
        { "referenceSource": "Default", "reference": "acme:matrikkel:brukernavn", "referenceType": "MaskinportenScope" },
        { "referenceSource": "Default", "reference": "https://example.com", "referenceType": "Uri" }
      ],
      "delegable": true,
      "visible": true,
      "hasCompetentAuthority": {
        "name": { "en": "Acme", "nb": "Acme", "nn": "Acme" },
        "organization": "999999999",
        "orgcode": "acme"
      },
      "keywords": [{ "word": "matrikkel", "language": "nb" }, { "word": "cadastre", "language": "en" }],
      "accessListMode": "Disabled",
      "selfIdentifiedUserEnabled": false,
      "enterpriseUserEnabled": false,
      "resourceType": "$resourceType",
      "authorizationReference": [{ "id": "urn:altinn:resource", "value": "acme-matrikkel-brukernavn" }],
      "isOneTimeConsent": false,
      "versionId": 3774
    }
""".trimIndent()
