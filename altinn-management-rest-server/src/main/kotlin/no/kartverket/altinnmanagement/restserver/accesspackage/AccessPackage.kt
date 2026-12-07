package no.kartverket.altinnmanagement.restserver.accesspackage

import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.client.AccessPackage as ClientAccessPackage

@Serializable
@JsonSchema.Description(
    "One of Altinn's access packages, with the values Altinn has, in Norwegian Bokmål. A field Altinn has no value for is left " +
        "out. A policy grants the package by its `urn`, and an organisation's administrators give it to the people who " +
        "act for the organisation.",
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

    @JsonSchema.Description("Whether the people who have the package can give it on to others.")
    val isDelegable: Boolean,

    @JsonSchema.Description("Whether an organisation's administrators can give the package to someone.")
    val isAssignable: Boolean,

    @JsonSchema.Description("Whether Altinn lets a resource's policy grant the package.")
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
@JsonSchema.Description("A group of areas, like `Allment` or `Bransje`, and the kind of party its packages are for.")
data class AccessPackageGroup(
    @JsonSchema.Description("The group's name.")
    val name: String,

    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description("The kind of party the packages are for: `Organisasjon` or `Person`.")
    val type: String? = null,
)
