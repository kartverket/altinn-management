package no.kartverket.altinnmanagement.restserver.filtering

import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.client.AccessList
import no.kartverket.altinnmanagement.client.GenericAccessResource
import no.kartverket.altinnmanagement.client.MaskinportenSchema

@Serializable
data class AccessFilter(
    val scopes: Filter,
    val resources: Filter,
) {
    // All, not any: otherwise a caller would see a resource that gives a scope the caller may not see
    fun allows(schema: MaskinportenSchema): Boolean =
        resources.allows(schema.resourceId.value) && schema.scopes.orEmpty().all(scopes::allows)

    fun allows(resource: GenericAccessResource): Boolean = resources.allows(resource.resourceId.value)

    fun allows(list: AccessList): Boolean = resources.allows(list.accessListId)

    companion object {
        val NOTHING = AccessFilter(Filter(emptyList(), emptyList()), Filter(emptyList(), emptyList()))
    }
}

@Serializable
data class Filter(
    val exact: List<String>,
    val prefix: List<String>,
) {
    init {
        require(prefix.none(String::isBlank)) { "A prefix must not be blank" }
    }

    fun allows(name: String): Boolean = name in exact || prefix.any { name.startsWith(it) }
}

internal fun <T> List<T>.allowedBy(
    accessFilter: AccessFilter?,
    isAllowed: AccessFilter.(T) -> Boolean,
): List<T> = if (accessFilter == null) this else filter { accessFilter.isAllowed(it) }
