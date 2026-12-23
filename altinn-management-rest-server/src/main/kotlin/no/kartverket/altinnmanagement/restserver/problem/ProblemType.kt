package no.kartverket.altinnmanagement.restserver.problem

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val PROBLEM_TYPE_PREFIX = "tag:kartverket.no,2026"

@Serializable
enum class ProblemType(val title: String) {
    @SerialName("$PROBLEM_TYPE_PREFIX:validation-error")
    VALIDATION_ERROR("Validation failed"),

    @SerialName("$PROBLEM_TYPE_PREFIX:malformed-request")
    MALFORMED_REQUEST("Malformed request"),

    @SerialName("$PROBLEM_TYPE_PREFIX:upstream-rejected")
    UPSTREAM_REJECTED("A service this API depends on rejected the request"),

    @SerialName("$PROBLEM_TYPE_PREFIX:not-found")
    NOT_FOUND("Not found"),

    @SerialName("$PROBLEM_TYPE_PREFIX:method-not-allowed")
    METHOD_NOT_ALLOWED("Method not allowed"),

    @SerialName("$PROBLEM_TYPE_PREFIX:conflict")
    CONFLICT("Conflict"),

    @SerialName("$PROBLEM_TYPE_PREFIX:precondition-failed")
    PRECONDITION_FAILED("Precondition failed"),

    @SerialName("$PROBLEM_TYPE_PREFIX:precondition-required")
    PRECONDITION_REQUIRED("Precondition required"),

    @SerialName("$PROBLEM_TYPE_PREFIX:upstream-error")
    UPSTREAM_ERROR("A service this API depends on failed"),

    @SerialName("$PROBLEM_TYPE_PREFIX:unsupported-policy")
    UNSUPPORTED_POLICY("The policy in Altinn has parts this API cannot show"),

    @SerialName("$PROBLEM_TYPE_PREFIX:internal-error")
    INTERNAL_ERROR("Internal error"),
}
