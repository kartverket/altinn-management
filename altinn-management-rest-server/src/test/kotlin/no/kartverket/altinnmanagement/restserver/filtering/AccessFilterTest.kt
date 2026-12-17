package no.kartverket.altinnmanagement.restserver.filtering

import no.kartverket.altinnmanagement.client.AccessList
import no.kartverket.altinnmanagement.client.AccessListConnection
import no.kartverket.altinnmanagement.client.GenericAccessResource
import no.kartverket.altinnmanagement.client.MaskinportenSchema
import no.kartverket.altinnmanagement.client.MultilingualText
import no.kartverket.altinnmanagement.client.ResourceId
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccessFilterTest {

    private val filter = AccessFilter(
        scopes = Filter(exact = listOf("acme:dokumentbestilling"), prefix = listOf("acme:tilgangsstyring:")),
        resources = Filter(exact = listOf("res-exact"), prefix = listOf("res-prefix-")),
    )

    @Test
    fun `allows a resource in exact, or that starts with a prefix, when it allows its scope`() {
        assertTrue(filter.allows(schema("res-exact", "acme:dokumentbestilling")))
        assertTrue(filter.allows(schema("res-prefix-demo", "acme:tilgangsstyring:demo.read")))
    }

    @Test
    fun `allows no other resource, even when it allows its scope`() {
        for (id in listOf("res-exact-2", "res-prefix", "acme-matrikkel-brukernavn")) {
            assertFalse(filter.allows(schema(id, "acme:dokumentbestilling")), id)
        }
    }

    @Test
    fun `allows a resource only when it allows all its scopes`() {
        assertTrue(filter.allows(schema("res-exact", "acme:dokumentbestilling", "acme:tilgangsstyring:demo.read")))
        assertFalse(filter.allows(schema("res-exact", "acme:dokumentbestilling", "acme:matrikkel:brukernavn")))
    }

    @Test
    fun `allows an access list whose id is an exact resource id or starts with a prefix for resources`() {
        assertTrue(filter.allows(accessList("res-prefix-kunder")))
        assertTrue(filter.allows(accessList("res-exact")))
        assertFalse(filter.allows(accessList("res-exact-2")))
        assertFalse(filter.allows(accessList("acme-matrikkel-kunder")))
    }

    @Test
    fun `allows a connection when it allows the resource's id, in exact or under a prefix`() {
        assertTrue(filter.allows(connection("res-exact")))
        assertTrue(filter.allows(connection("res-prefix-demo")))
        assertFalse(filter.allows(connection("acme-matrikkel-api")))
    }

    @Test
    fun `allows nothing when all lists are empty`() {
        assertFalse(AccessFilter.NOTHING.allows(schema("res-exact", "acme:dokumentbestilling")))
    }

    @Test
    fun `refuses a blank prefix, which would allow everything`() {
        for (prefix in listOf("", " ")) {
            val e = assertFailsWith<IllegalArgumentException>("\"$prefix\"") { Filter(emptyList(), listOf(prefix)) }

            assertContains(e.message!!, "must not be blank", message = "\"$prefix\"")
        }
    }

    @Test
    fun `a list is kept whole when filtering is off, and filtered when it is on`() {
        val schemas = listOf(schema("res-exact", "acme:dokumentbestilling"), schema("acme-matrikkel-brukernavn", "acme:matrikkel:brukernavn"))

        assertEquals(schemas, schemas.allowedBy(null) { allows(it) })
        assertEquals(listOf("res-exact"), schemas.allowedBy(filter) { allows(it) }.map { it.resourceId.value })
    }

    @Test
    fun `allows a GenericAccessResource by its id alone, since it has no scopes`() {
        assertTrue(filter.allows(genericAccessResource("res-exact")))
        assertTrue(filter.allows(genericAccessResource("res-prefix-demo")))
        assertFalse(filter.allows(genericAccessResource("acme-matrikkel-brukernavn")))
        assertFalse(AccessFilter.NOTHING.allows(genericAccessResource("res-exact")))
    }

    @Test
    fun `a list of GenericAccessResources is kept whole when filtering is off, and filtered when it is on`() {
        val resources = listOf(genericAccessResource("res-exact"), genericAccessResource("acme-matrikkel-brukernavn"))

        assertEquals(resources, resources.allowedBy(null) { allows(it) })
        assertEquals(listOf("res-exact"), resources.allowedBy(filter) { allows(it) }.map { it.resourceId.value })
    }

    private fun schema(id: String, vararg scopes: String) = MaskinportenSchema(
        resourceId = ResourceId.of(id),
        scopes = scopes.toList(),
        title = noText,
        description = noText,
        delegationDescription = noText,
        homepage = null,
        contactPoints = emptyList(),
        keywords = emptyList(),
        status = null,
        delegable = true,
        visible = true,
        accessListMode = null,
    )

    private fun genericAccessResource(id: String) = GenericAccessResource(
        resourceId = ResourceId.of(id),
        title = noText,
        description = noText,
        delegationDescription = noText,
        homepage = null,
        contactPoints = emptyList(),
        keywords = emptyList(),
        status = null,
        delegable = true,
        visible = true,
        accessListMode = null,
    )

    private val noText = MultilingualText(en = null, nb = null, nn = null)

    private fun accessList(id: String) = AccessList(id, urn = null, name = null, description = null, createdAt = null, updatedAt = null)

    private fun connection(resourceId: String) = AccessListConnection(resourceId, actions = emptyList(), createdAt = "", updatedAt = "")
}
