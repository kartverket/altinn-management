package no.kartverket.altinnmanagement.client

import kotlinx.serialization.Serializable

public data class AccessList(
    public val accessListId: String,
    public val urn: String?,
    public val name: String?,
    public val description: String?,
    public val createdAt: String?,
    public val updatedAt: String?,
)

@Serializable
internal data class AltinnAccessList(
    val identifier: String,
    val urn: String? = null,
    val name: String? = null,
    val description: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val resourceConnections: List<AltinnResourceConnection>? = null,
) {
    fun toAccessList(): AccessList = AccessList(identifier, urn, name, description, createdAt, updatedAt)
}

@Serializable
internal data class AltinnAccessListContent(val name: String, val description: String)

/**
 * A connection between an access list and the resource [resourceId]. When the resource's access list mode is on, only
 * the organisations on a connected list get access to it, for the [actions] given, or for every action when there are
 * none.
 *
 * [resourceId] is the id as Altinn gives it. It is not checked against the rule for a new resource's id, so that a
 * resource made before that rule does not make the whole answer fail.
 */
public data class AccessListConnection(
    public val resourceId: String,
    public val actions: List<String>,
    public val createdAt: String,
    public val updatedAt: String,
)

// Altinn leaves out actionFilters when the connection is for every action
@Serializable
internal data class AltinnResourceConnection(
    val resourceIdentifier: String,
    val actionFilters: List<String>? = null,
    val createdAt: String,
    val updatedAt: String,
) {
    fun toConnection(): AccessListConnection = AccessListConnection(resourceIdentifier, actionFilters.orEmpty(), createdAt, updatedAt)
}

@Serializable
internal data class AltinnConnectionContent(val actionFilters: List<String>)

@Serializable
internal data class AltinnResourceConnectionPage(
    val links: AltinnPageLinks = AltinnPageLinks(),
    val data: List<AltinnResourceConnection>,
)

@Serializable
internal data class AltinnAccessListPage(
    val links: AltinnPageLinks = AltinnPageLinks(),
    val data: List<AltinnAccessList>,
)

@Serializable
internal data class AltinnPageLinks(val next: String? = null)
