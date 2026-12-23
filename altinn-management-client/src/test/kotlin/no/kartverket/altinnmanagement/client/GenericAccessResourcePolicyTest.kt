package no.kartverket.altinnmanagement.client

import kotlinx.coroutines.runBlocking
import no.kartverket.altinnmanagement.client.auth.AccessToken
import no.kartverket.altinnmanagement.client.exception.UnsupportedPolicyException
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.support.resourceJson
import no.kartverket.altinnmanagement.client.support.response
import no.kartverket.altinnmanagement.client.support.testOwner
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GenericAccessResourcePolicyTest {

    private val id = ResourceId.of("acme-geonorge")

    private val eksplisitt = "urn:altinn:accesspackage:eksplisitt"

    @Test
    fun `writes acme-geonorge's policy as Altinn Studio wrote it in TT02`() {
        val policy = GenericAccessResourcePolicy(
            minimumAuthenticationLevel = AuthenticationLevels(endUser = 4, organisation = 3),
            rules = listOf(
                PolicyRule(subjects = listOf(listOf(eksplisitt)), actions = listOf("access")),
                PolicyRule(
                    subjects = listOf(listOf(eksplisitt)),
                    actions = listOf("download"),
                    subResources = listOf(mapOf("urn:acme:geonorge" to "dataset")),
                ),
            ),
        )

        val expected = parse(javaClass.getResource("/acme-geonorge-policy.xml")!!.readText())
        val actual = parse(genericAccessResourcePolicy(id, policy))
        assertTrue(expected.isEqualNode(actual), genericAccessResourcePolicy(id, policy))
    }

    @Test
    fun `gives each group of subjects, sub-resource and action its own alternative in the rule`() {
        val rule = PolicyRule(
            subjects = listOf(listOf(eksplisitt), listOf("urn:altinn:rolecode:dagl")),
            actions = listOf("read", "write"),
            subResources = listOf(mapOf("urn:acme:geonorge" to "dataset"), mapOf("urn:acme:geonorge" to "service")),
        )

        val anyOfs = elements(parse(xacml(rule)), "AnyOf")

        assertEquals(listOf(2, 2, 2), anyOfs.map { elements(it, "AllOf").size })
        assertEquals(listOf("urn:altinn:accesspackage", "urn:altinn:rolecode"), attributeIds(anyOfs[0]))
        assertEquals(listOf("eksplisitt", "dagl"), values(anyOfs[0]))
        assertEquals(listOf("acme-geonorge", "dataset", "acme-geonorge", "service"), values(anyOfs[1]))
        assertEquals(listOf("read", "write"), values(anyOfs[2]))
    }

    @Test
    fun `takes the owner and the list as the value of an access list`() {
        val subjects = elements(parse(xacml(PolicyRule(listOf(listOf("urn:altinn:access-list:acme:testliste")), listOf("read")))), "AnyOf")[0]

        assertEquals(listOf("urn:altinn:access-list"), attributeIds(subjects))
        assertEquals(listOf("acme:testliste"), values(subjects))
    }

    @Test
    fun `writes a level for system users when there is one`() {
        val policy = GenericAccessResourcePolicy(AuthenticationLevels(systemUser = 2), listOf(PolicyRule(listOf(listOf(eksplisitt)), listOf("read"))))

        val assignment = elements(parse(genericAccessResourcePolicy(id, policy)), "AttributeAssignmentExpression").single()

        assertEquals("urn:altinn:minimum-authenticationlevel-systemuser", assignment.getAttribute("Category"))
        assertEquals("2", assignment.textContent.trim())
    }

    @Test
    fun `writes no levels when there are none`() {
        val policy = GenericAccessResourcePolicy(rules = listOf(PolicyRule(listOf(listOf(eksplisitt)), listOf("read"))))

        assertEquals(emptyList(), elements(parse(genericAccessResourcePolicy(id, policy)), "ObligationExpressions"))
    }

    @Test
    fun `keeps text with XML characters as it was given`() {
        val description = """Only <dataset> & "service" | 'metadata'"""
        val rule = PolicyRule(listOf(listOf(eksplisitt)), listOf("read & write"), listOf(mapOf("urn:acme:geonorge" to "a<b")), description)

        val document = parse(xacml(rule))

        assertEquals(description, elements(document, "Description").single().textContent)
        assertEquals(listOf("read & write"), values(elements(document, "AnyOf")[2]))
        assertEquals(listOf("acme-geonorge", "a<b"), values(elements(document, "AnyOf")[1]))
    }

    @Test
    fun `keeps line breaks and tabs as they were given`() {
        val description = "First line\r\nSecond\tline"
        val rule = PolicyRule(listOf(listOf(eksplisitt)), listOf("read"), listOf(mapOf("urn:acme:geo\tnorge\r\n" to "a\rb\nc\td")), description)

        val document = parse(xacml(rule))

        assertEquals(description, elements(document, "Description").single().textContent)
        assertEquals(listOf("urn:altinn:resource", "urn:acme:geo\tnorge\r\n"), attributeIds(elements(document, "AnyOf")[1]))
        assertEquals(listOf("acme-geonorge", "a\rb\nc\td"), values(elements(document, "AnyOf")[1]))
    }

    @Test
    fun `puts a group of subjects in one alternative, so a user must match all of them`() {
        val rule = PolicyRule(subjects = listOf(listOf(eksplisitt, "urn:altinn:rolecode:dagl"), listOf("urn:altinn:rolecode:lede")), actions = listOf("read"))

        val subjects = elements(parse(xacml(rule)), "AnyOf")[0]

        assertEquals(listOf(2, 1), elements(subjects, "AllOf").map { elements(it, "Match").size })
        assertEquals(listOf("eksplisitt", "dagl", "lede"), values(subjects))
    }

    @Test
    fun `writes the effect of each rule`() {
        val policy = GenericAccessResourcePolicy(
            rules = listOf(
                PolicyRule(listOf(listOf(eksplisitt)), listOf("read")),
                PolicyRule(listOf(listOf("urn:altinn:rolecode:dagl")), listOf("read"), effect = PolicyEffect.DENY),
            ),
        )

        val rules = elements(parse(genericAccessResourcePolicy(id, policy)), "Rule")

        assertEquals(listOf("Permit", "Deny"), rules.map { it.getAttribute("Effect") })
    }

    @Test
    fun `refuses a subject that is not a URN`() {
        for (subject in listOf("eksplisitt", "urn:altinn:rolecode:", ":dagl")) {
            assertFailsWith<IllegalArgumentException>(subject) { PolicyRule(listOf(listOf(subject)), listOf("read")) }
        }
    }

    @Test
    fun `refuses a blank action`() {
        assertFailsWith<IllegalArgumentException> { PolicyRule(listOf(listOf(eksplisitt)), listOf(" ")) }
    }

    @Test
    fun `refuses a sub-resource that is empty, has a blank attribute id or value, or names the resource again`() {
        for (subResource in listOf(emptyMap(), mapOf(" " to "dataset"), mapOf("urn:acme:geonorge" to ""), mapOf("urn:altinn:resource" to "acme-annen"))) {
            assertFailsWith<IllegalArgumentException>(subResource.toString()) {
                PolicyRule(listOf(listOf(eksplisitt)), listOf("read"), listOf(subResource, mapOf("urn:acme:geonorge" to "dataset")))
            }
        }
    }

    @Test
    fun `refuses an access list without both its owner and the list`() {
        for (subject in listOf("urn:altinn:access-list:sperreliste", "urn:altinn:access-list:acme:", "urn:altinn:access-list")) {
            assertFailsWith<IllegalArgumentException>(subject) { PolicyRule(listOf(listOf(subject)), listOf("read")) }
        }
    }

    @Test
    fun `refuses an access list whose prefix is not in lower case`() {
        assertFailsWith<IllegalArgumentException> { PolicyRule(listOf(listOf("URN:Altinn:Access-List:acme:testliste")), listOf("read")) }
    }

    @Test
    fun `refuses a policy without rules`() {
        assertFailsWith<IllegalArgumentException> { GenericAccessResourcePolicy(rules = emptyList()) }
    }

    @Test
    fun `refuses a rule without subjects or actions, or with an empty group of subjects`() {
        assertFailsWith<IllegalArgumentException> { PolicyRule(emptyList(), listOf("read")) }
        assertFailsWith<IllegalArgumentException> { PolicyRule(listOf(emptyList()), listOf("read")) }
        assertFailsWith<IllegalArgumentException> { PolicyRule(listOf(listOf(eksplisitt)), emptyList()) }
    }

    @Test
    fun `sends the policy with a boundary it does not contain, within MIME's 70 characters`(): Unit = runBlocking {
        val sent = mutableListOf<OutgoingRequest>()
        val client = ResourceRegistryClient(
            AltinnEnvironment.TT02.platformBaseUrl,
            OutgoingHttpClient { request ->
                sent += request
                if (request.method == HttpMethod.GET) response(200, "application/json", resourceJson("GenericAccessResource")) else response(201, "", "")
            },
            testOwner,
        ) { AccessToken.of("token") }
        val description = "--AltinnManagementPolicyBoundary" + "-".repeat(100)
        val rule = PolicyRule(listOf(listOf(eksplisitt)), listOf("read"), description = description)

        assertNotNull(client.setGenericAccessResourcePolicy(ResourceId.of("acme-matrikkel-brukernavn"), GenericAccessResourcePolicy(rules = listOf(rule))))

        val put = sent.single { it.method == HttpMethod.PUT }
        val boundary = put.headers.getValue("Content-Type").removePrefix("multipart/form-data; boundary=")
        assertTrue(boundary.length <= 70 && boundary !in description, boundary)
        val body = put.body!!.decodeToString()
        assertTrue(body.startsWith("--$boundary\r\n") && body.endsWith("\r\n--$boundary--\r\n"), body)
    }

    @Test
    fun `reads acme-geonorge's policy as Altinn Studio wrote it in TT02`() {
        val expected = GenericAccessResourcePolicy(
            minimumAuthenticationLevel = AuthenticationLevels(endUser = 4, organisation = 3),
            rules = listOf(
                PolicyRule(subjects = listOf(listOf(eksplisitt)), actions = listOf("access")),
                PolicyRule(
                    subjects = listOf(listOf(eksplisitt)),
                    actions = listOf("download"),
                    subResources = listOf(mapOf("urn:acme:geonorge" to "dataset")),
                ),
            ),
        )

        assertEquals(expected, parseGenericAccessResourcePolicy(id, javaClass.getResource("/acme-geonorge-policy.xml")!!.readBytes()))
    }

    @Test
    fun `reads back every part of a policy it wrote`() {
        val policy = GenericAccessResourcePolicy(
            minimumAuthenticationLevel = AuthenticationLevels(endUser = 3, systemUser = 2),
            rules = listOf(
                PolicyRule(
                    subjects = listOf(listOf(eksplisitt, "urn:altinn:rolecode:dagl"), listOf("urn:altinn:access-list:acme:testliste")),
                    actions = listOf("read", "write"),
                    subResources = listOf(mapOf("urn:acme:geonorge" to "dataset", "urn:acme:format" to "a<b"), mapOf("urn:acme:geonorge" to "service")),
                    description = """Only <dataset> & "service"""",
                ),
                PolicyRule(subjects = listOf(listOf("urn:altinn:rolecode:revi")), actions = listOf("access"), effect = PolicyEffect.DENY),
            ),
        )

        assertEquals(policy, read(genericAccessResourcePolicy(id, policy)))
    }

    @Test
    fun `reads a rule that also covers the whole resource as covering it`() {
        val whole = xacml(PolicyRule(listOf(listOf(eksplisitt)), listOf("read")))
        val resourceOnly = Regex("""<xacml:AllOf>\n<xacml:Match MatchId="$EQUAL">.*?</xacml:AllOf>\n""", RegexOption.DOT_MATCHES_ALL).find(whole)!!.value
        val dataset = xacml(PolicyRule(listOf(listOf(eksplisitt)), listOf("read"), listOf(mapOf("urn:acme:geonorge" to "dataset"))))
        val resources = "<xacml:AnyOf>\n<xacml:AllOf>\n<xacml:Match MatchId=\"$EQUAL\">"
        assertTrue(resources in dataset, dataset)

        val policy = read(dataset.replaceFirst(resources, "<xacml:AnyOf>\n$resourceOnly<xacml:AllOf>\n<xacml:Match MatchId=\"$EQUAL\">"))

        assertEquals(emptyList(), policy.rules.single().subResources)
    }

    @Test
    fun `refuses a policy with a part it cannot show`() {
        val written = genericAccessResourcePolicy(id, GenericAccessResourcePolicy(AuthenticationLevels(endUser = 3), listOf(PolicyRule(listOf(listOf(eksplisitt)), listOf("read")))))
        val changes = mapOf(
            "a rule with another effect" to ("Effect=\"Permit\"" to "Effect=\"NotApplicable\""),
            "a match on case for a subject" to ("$IGNORE_CASE\">\n<xacml:AttributeValue DataType=\"$STRING\">eksplisitt" to "$EQUAL\">\n<xacml:AttributeValue DataType=\"$STRING\">eksplisitt"),
            "a rule with a condition" to ("</xacml:Target>\n</xacml:Rule>" to "</xacml:Target>\n<xacml:Condition />\n</xacml:Rule>"),
            "a match on case for an action" to ("$IGNORE_CASE\">\n<xacml:AttributeValue DataType=\"$STRING\">read" to "$EQUAL\">\n<xacml:AttributeValue DataType=\"$STRING\">read"),
            "an organisation number as an integer" to ("DataType=\"$STRING\">eksplisitt" to "DataType=\"http://www.w3.org/2001/XMLSchema#integer\">eksplisitt"),
            "a rule for another resource" to (">acme-geonorge<" to ">acme-annen<"),
            "a policy-wide target" to ("<xacml:Target />" to "<xacml:Target><xacml:AnyOf /></xacml:Target>"),
            "a policy description" to ("<xacml:Target />" to "<xacml:Description>Policy</xacml:Description>\n<xacml:Target />"),
            "an obligation that is not a level" to ("urn:altinn:minimum-authenticationlevel\"" to "urn:altinn:other\""),
            "a level with another obligation id" to (":authenticationLevel1\"" to ":authenticationLevel2\""),
            "a level with another assignment id" to ("obligation1-assignment1\"" to "obligation1-assignment2\""),
            "a level with an issuer" to ("Category=\"urn:altinn:minimum-authenticationlevel\"" to "Category=\"urn:altinn:minimum-authenticationlevel\" Issuer=\"acme\""),
            "a subject with a colon in its value" to (">eksplisitt<" to ">team:eksplisitt<"),
            "a match with an issuer" to ("MustBePresent=\"false\"" to "MustBePresent=\"false\" Issuer=\"acme\""),
            "a match that must be present" to ("MustBePresent=\"false\"" to "MustBePresent=\"true\""),
            "two AnyOfs for the subjects" to ("<xacml:Target>\n<xacml:AnyOf>" to "<xacml:Target>\n${subjectAnyOf("dagl")}\n<xacml:AnyOf>"),
            "a document type" to ("<?xml version=\"1.0\" encoding=\"utf-8\"?>" to "<?xml version=\"1.0\" encoding=\"utf-8\"?><!DOCTYPE p [<!ENTITY e \"e\">]>"),
            "rules combined with permit-overrides" to (":deny-overrides\"" to ":permit-overrides\""),
            "an access list without its owner" to ("AttributeId=\"urn:altinn:accesspackage\"" to "AttributeId=\"urn:altinn:access-list\""),
            "an access list in another case" to (
                "eksplisitt</xacml:AttributeValue>\n<xacml:AttributeDesignator AttributeId=\"urn:altinn:accesspackage\"" to
                    "acme:testliste</xacml:AttributeValue>\n<xacml:AttributeDesignator AttributeId=\"urn:altinn:ACCESS-LIST\""
                ),
        )

        for ((name, change) in changes) {
            val (old, new) = change
            assertTrue(old in written, "$name: the policy has no $old")
            assertFailsWith<UnsupportedPolicyException>(name) { read(written.replace(old, new)) }
        }
        assertFailsWith<UnsupportedPolicyException> { read("Unable to find requested policy") }
    }

    @Test
    fun `gives a policy it cannot hold the ETag of its file, which changes with any byte`(): Unit = runBlocking {
        val resourceId = ResourceId.of("acme-matrikkel-brukernavn")
        fun client(policy: String) = ResourceRegistryClient(
            AltinnEnvironment.TT02.platformBaseUrl,
            OutgoingHttpClient { request ->
                if (request.url.path.endsWith("/policy")) response(200, "text/xml", policy) else response(200, "application/json", resourceJson("GenericAccessResource"))
            },
            testOwner,
        )

        val etag = client("<other />").getGenericAccessResourcePolicyETag(resourceId)

        assertNotNull(etag)
        assertEquals(etag, assertFailsWith<UnsupportedPolicyException> { client("<other />").getGenericAccessResourcePolicy(resourceId) }.etag)
        assertNotEquals(etag, client("<other/>").getGenericAccessResourcePolicyETag(resourceId))
    }

    private fun subjectAnyOf(role: String) = """
        <xacml:AnyOf><xacml:AllOf><xacml:Match MatchId="$IGNORE_CASE">
        <xacml:AttributeValue DataType="$STRING">$role</xacml:AttributeValue>
        <xacml:AttributeDesignator AttributeId="urn:altinn:rolecode" Category="urn:oasis:names:tc:xacml:1.0:subject-category:access-subject" DataType="$STRING" MustBePresent="false" />
        </xacml:Match></xacml:AllOf></xacml:AnyOf>
    """.trimIndent()

    private fun read(xml: String) = parseGenericAccessResourcePolicy(id, xml.encodeToByteArray())

    private fun xacml(rule: PolicyRule) = genericAccessResourcePolicy(id, GenericAccessResourcePolicy(rules = listOf(rule)))

    private fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isIgnoringElementContentWhitespace = true
        }
        return factory.newDocumentBuilder().parse(xml.byteInputStream()).apply { removeBlankText(documentElement) }
    }

    private fun removeBlankText(node: Node) {
        for (child in (0 until node.childNodes.length).map(node.childNodes::item)) {
            if (child.nodeType == Node.TEXT_NODE && child.textContent.isBlank()) node.removeChild(child) else removeBlankText(child)
        }
    }

    private fun elements(node: Node, name: String): List<Element> {
        val found = if (node is Document) node.getElementsByTagNameNS(XACML, name) else (node as Element).getElementsByTagNameNS(XACML, name)
        return (0 until found.length).map { found.item(it) as Element }
    }

    private fun attributeIds(anyOf: Element) = elements(anyOf, "AttributeDesignator").map { it.getAttribute("AttributeId") }

    private fun values(anyOf: Element) = elements(anyOf, "AttributeValue").map { it.textContent }

    private companion object {
        const val XACML = "urn:oasis:names:tc:xacml:3.0:core:schema:wd-17"
        const val STRING = "http://www.w3.org/2001/XMLSchema#string"
        const val EQUAL = "urn:oasis:names:tc:xacml:1.0:function:string-equal"
        const val IGNORE_CASE = "urn:oasis:names:tc:xacml:3.0:function:string-equal-ignore-case"
    }
}
