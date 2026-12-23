package no.kartverket.altinnmanagement.restserver.genericaccessresource

/** A policy as Altinn gives it, with one rule for [subject] to read acme-matrikkel-brukernavn. */
internal fun policyXml(
    effect: String = "Permit",
    levels: Boolean = true,
    subject: Pair<String, String> = "urn:altinn:rolecode" to "dagl",
): String {
    val string = "http://www.w3.org/2001/XMLSchema#string"
    fun match(function: String, value: String, attributeId: String, category: String) = """
        <xacml:AnyOf><xacml:AllOf><xacml:Match MatchId="urn:oasis:names:tc:xacml:$function">
        <xacml:AttributeValue DataType="$string">$value</xacml:AttributeValue>
        <xacml:AttributeDesignator AttributeId="$attributeId" Category="$category" DataType="$string" MustBePresent="false" />
        </xacml:Match></xacml:AllOf></xacml:AnyOf>
    """.trimIndent()
    val obligation = """
        <xacml:ObligationExpressions><xacml:ObligationExpression ObligationId="urn:altinn:obligation:authenticationLevel1" FulfillOn="Permit">
        <xacml:AttributeAssignmentExpression AttributeId="urn:altinn:obligation1-assignment1" Category="urn:altinn:minimum-authenticationlevel">
        <xacml:AttributeValue DataType="http://www.w3.org/2001/XMLSchema#integer">3</xacml:AttributeValue>
        </xacml:AttributeAssignmentExpression></xacml:ObligationExpression></xacml:ObligationExpressions>
    """.trimIndent()
    return """
        <?xml version="1.0" encoding="utf-8"?>
        <xacml:Policy xmlns:xacml="urn:oasis:names:tc:xacml:3.0:core:schema:wd-17" PolicyId="urn:altinn:policyid:1" Version="1.0" RuleCombiningAlgId="urn:oasis:names:tc:xacml:3.0:rule-combining-algorithm:deny-overrides">
        <xacml:Target />
        <xacml:Rule RuleId="urn:altinn:resource:acme-matrikkel-brukernavn:ruleid:1" Effect="$effect">
        <xacml:Target>
        ${match("3.0:function:string-equal-ignore-case", subject.second, subject.first, "urn:oasis:names:tc:xacml:1.0:subject-category:access-subject")}
        ${match("1.0:function:string-equal", "acme-matrikkel-brukernavn", "urn:altinn:resource", "urn:oasis:names:tc:xacml:3.0:attribute-category:resource")}
        ${match("3.0:function:string-equal-ignore-case", "read", "urn:oasis:names:tc:xacml:1.0:action:action-id", "urn:oasis:names:tc:xacml:3.0:attribute-category:action")}
        </xacml:Target>
        </xacml:Rule>
        ${if (levels) obligation else ""}
        </xacml:Policy>
    """.trim()
}
