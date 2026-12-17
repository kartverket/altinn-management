package no.kartverket.altinnmanagement.client

/**
 * The organisation whose resources and access lists a [ResourceRegistryClient] manages: its organisation number in
 * Enhetsregisteret, like `991825827`, and its org code in Altinn, like `digdir`.
 */
public data class ResourceOwner(
    public val organisationNumber: String,
    public val orgCode: String,
) {
    init {
        require(ORGANISATION_NUMBER.matches(organisationNumber)) {
            "Expected an organisation number of 9 digits, but was \"$organisationNumber\""
        }
        // The org code goes into the path of every access list call and into access list URNs
        require(ORG_CODE.matches(orgCode)) {
            "Expected an org code of a-z and 0-9, but was \"$orgCode\""
        }
    }

    private companion object {
        val ORGANISATION_NUMBER = Regex("[0-9]{9}")
        val ORG_CODE = Regex("[a-z0-9]+")
    }
}
