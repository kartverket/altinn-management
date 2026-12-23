package no.kartverket.altinnmanagement.restserver

import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.restserver.problem.PreconditionFailedException
import no.kartverket.altinnmanagement.restserver.problem.PreconditionRequiredException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ETagTest {

    @Serializable
    private data class Thing(val a: String, val b: Int? = null)

    @Test
    fun `gives a strong ETag in quotes, the same for the same value`() {
        val etag = etagOf(Thing("x"))

        assertTrue(Regex("^\"[A-Za-z0-9_-]{43}\"$").matches(etag), etag)
        assertEquals(etag, etagOf(Thing("x")))
    }

    @Test
    fun `gives another ETag when any field changes`() {
        assertNotEquals(etagOf(Thing("x")), etagOf(Thing("x", 1)))
    }

    @Test
    fun `requires If-Match, and does not take a star`() {
        for (header in listOf(null, "", " ", "*")) {
            assertFailsWith<PreconditionRequiredException>(header) { ifMatch(header) }
        }
    }

    @Test
    fun `matches only the ETag of the current value, and not a weak one`() {
        val current = Thing("x")

        checkIfMatch(etagOf(current), current)
        assertFailsWith<PreconditionFailedException> { checkIfMatch(etagOf(Thing("y")), current) }
        assertFailsWith<PreconditionFailedException> { checkIfMatch("W/${etagOf(current)}", current) }
    }

    @Test
    fun `takes If-None-Match star for a policy only when If-Match is absent`() {
        assertNull(policyIfMatch(null, "*"))
        assertEquals("\"a\"", policyIfMatch("\"a\"", "*"))
        assertFailsWith<PreconditionRequiredException> { policyIfMatch(null, "\"a\"") }
        assertFailsWith<PreconditionRequiredException> { policyIfMatch("*", null) }
    }
}
