package no.kartverket.altinnmanagement.client

import kotlin.test.Test
import kotlin.test.assertFailsWith

class ResourceOwnerTest {

    @Test
    fun `an organisation number must be 9 digits`() {
        for (number in listOf("99999999", "9999999999", "99999999a", "")) {
            assertFailsWith<IllegalArgumentException>(number) { ResourceOwner(number, "acme") }
        }
    }

    @Test
    fun `an org code must be a-z and 0-9, so it cannot change the path of an access list call`() {
        for (orgCode in listOf("", "Acme", "acme/x", "../acme", "acme x")) {
            assertFailsWith<IllegalArgumentException>(orgCode) { ResourceOwner("999999999", orgCode) }
        }
    }
}
