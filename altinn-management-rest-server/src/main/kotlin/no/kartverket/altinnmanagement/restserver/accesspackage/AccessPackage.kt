package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.client.AccessPackage as ClientAccessPackage

@Serializable
@JsonSchema.Description(
    "One of Altinn's access packages, with the values Altinn has, in the language asked for. A field Altinn has no value for is left " +
        "out. A policy grants the package by its `urn`. People get it from an administrator, through a role in a " +
        "public register, or from a firm that acts for a client.",
)
data class AccessPackage(
    @JsonSchema.Description("The package's id in Altinn.")
    val id: String,

    @JsonSchema.Description("The package as a subject in a policy, like `urn:altinn:accesspackage:tinglysing-eiendom`.")
    val urn: String,

    @JsonSchema.Description("The package's name.")
    val name: String,

    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description("What the package gives access to.")
    val description: String? = null,

    @JsonSchema.Description("The area of work the package is in.")
    val area: AccessPackageArea,

    @JsonSchema.Description("The group of areas the package is in.")
    val group: AccessPackageGroup,

    @JsonSchema.Description(
        "Whether a party that holds the package for someone else, like an accounting firm for a client, can pass it " +
            "on inside its own organisation.",
    )
    val isDelegable: Boolean,

    @JsonSchema.Description(
        "Whether the party the package is for can give it directly to someone, like a company's access manager " +
            "giving it to an employee.",
    )
    val isAssignable: Boolean,

    @JsonSchema.Description(
        "Whether Altinn offers the package for use in a resource's policy.",
    )
    val isResourcePolicyAvailable: Boolean,
) {
    companion object {
        fun from(accessPackage: ClientAccessPackage) = AccessPackage(
            id = accessPackage.id,
            urn = accessPackage.urn,
            name = accessPackage.name,
            description = accessPackage.description,
            area = AccessPackageArea(accessPackage.area.urn, accessPackage.area.name, accessPackage.area.description),
            group = AccessPackageGroup(accessPackage.group.name, accessPackage.group.type),
            isDelegable = accessPackage.isDelegable,
            isAssignable = accessPackage.isAssignable,
            isResourcePolicyAvailable = accessPackage.isResourcePolicyAvailable,
        )
    }
}

@Serializable
@JsonSchema.Description("An area of work, like taxes or construction, that holds access packages.")
data class AccessPackageArea(
    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description("The area's URN, like `accesspackage:area:bygg_anlegg_og_eiendom`.")
    val urn: String? = null,

    @JsonSchema.Description("The area's name.")
    val name: String,

    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description("What the area covers.")
    val description: String? = null,
)

@Serializable
@JsonSchema.Description(
    "A group of areas, like `Allment` or `Bransje`, and the kind of party its packages let you act on behalf of.",
)
data class AccessPackageGroup(
    @JsonSchema.Description("The group's name.")
    val name: String,

    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description(
        "The kind of party a package lets you act on behalf of: `Organisasjon` or `Person`. Altinn does not translate it.",
    )
    val type: String? = null,
)
