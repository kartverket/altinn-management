package no.kartverket.altinnmanagement.client

import kotlinx.serialization.Serializable

/**
 * One of Altinn's access packages. A policy grants it as the subject [urn], and an organisation's administrators give
 * it to the people who act for the organisation. Only a package that [isResourcePolicyAvailable] can be used in a
 * resource's policy.
 */
public data class AccessPackage(
    public val id: String,
    public val urn: String,
    public val name: String,
    public val description: String?,
    public val area: AccessPackageArea,
    public val group: AccessPackageGroup,
    public val isDelegable: Boolean,
    public val isAssignable: Boolean,
    public val isResourcePolicyAvailable: Boolean,
)

/** The area of work an access package is in, like taxes or construction. */
public data class AccessPackageArea(
    public val urn: String?,
    public val name: String,
    public val description: String?,
)

/** The group of areas an access package is in, and the [type] of party it is for, like `Organisasjon` or `Person`. */
public data class AccessPackageGroup(
    public val name: String,
    public val type: String?,
)

@Serializable
internal data class AltinnAreaGroup(
    val name: String,
    val type: String? = null,
    val areas: List<AltinnArea>? = null,
)

@Serializable
internal data class AltinnArea(
    val urn: String? = null,
    val name: String,
    val description: String? = null,
    val packages: List<AltinnPackage>? = null,
)

@Serializable
internal data class AltinnPackage(
    val id: String,
    val urn: String,
    val name: String,
    val description: String? = null,
    val isDelegable: Boolean,
    val isAssignable: Boolean,
    val isResourcePolicyAvailable: Boolean,
)

// Altinn writes an empty list as null as well as leaving it out
internal fun List<AltinnAreaGroup>.toAccessPackages(): List<AccessPackage> = flatMap { group ->
    group.areas.orEmpty().flatMap { area ->
        area.packages.orEmpty().map { p ->
            AccessPackage(
                id = p.id,
                urn = p.urn,
                name = p.name,
                description = p.description,
                area = AccessPackageArea(area.urn, area.name, area.description),
                group = AccessPackageGroup(group.name, group.type),
                isDelegable = p.isDelegable,
                isAssignable = p.isAssignable,
                isResourcePolicyAvailable = p.isResourcePolicyAvailable,
            )
        }
    }
}
