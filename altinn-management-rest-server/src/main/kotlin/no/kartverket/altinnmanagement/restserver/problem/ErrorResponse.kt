package no.kartverket.altinnmanagement.restserver.problem

import io.ktor.http.HttpStatusCode
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import kotlinx.serialization.Serializable

@Serializable
data class ErrorResponse(
    @JsonSchema.Description(
        """What went wrong, as a name that does not change, so your code can rely on it.

- `tag:kartverket.no,2026:validation-error` (400): one or more fields are missing or invalid. `errors` lists all of
  them.
- `tag:kartverket.no,2026:malformed-request` (400): the request could not be read, for example a body that is not
  valid JSON, a field with the wrong type, or a `Content-Type` that is not `application/json`.
- `tag:kartverket.no,2026:upstream-rejected` (400): the values passed this API's checks, but Altinn rejected them.
- `tag:kartverket.no,2026:not-found` (404): there is nothing at this path: no endpoint, or no MaskinportenSchema,
  GenericAccessResource or access list with this id.
- `tag:kartverket.no,2026:method-not-allowed` (405): the endpoint at this path does not accept this HTTP method.
- `tag:kartverket.no,2026:conflict` (409): the request clashes with what Altinn has, for example a resource or
  access list id that is taken.
- `tag:kartverket.no,2026:precondition-failed` (412): the object has changed since you got its ETag. Nothing was
  changed. Get it again, make your change and send the new ETag in `If-Match`.
- `tag:kartverket.no,2026:precondition-required` (428): the request needs `If-Match` with the ETag from GET on the
  same path. Nothing was changed.
- `tag:kartverket.no,2026:upstream-error` (502): this API could not get a usable answer from Altinn, or from the
  service that says which resources and scopes the calling app has access to. Your request did not cause it.
- `tag:kartverket.no,2026:unsupported-policy` (502): the policy in Altinn has parts this API cannot show, such as a
  rule with a condition. Asking again gives the same answer until the policy in Altinn is replaced. The response has
  its `ETag`, so you can replace it with a PUT, but what it has now is then lost.
- `tag:kartverket.no,2026:internal-error` (500): an unexpected error in this API.""",
    )
    val type: ProblemType,

    @JsonSchema.Description("A short name for the `type`, the same every time.")
    val title: String,

    @JsonSchema.Description("The HTTP status code, the same as the response's.")
    val status: Int,

    @JsonSchema.Description(
        "What went wrong this time, for people to read. Left out when `title` says it all. The wording may change, " +
            "so check `type` in your code.",
    )
    val detail: String? = null,

    @JsonSchema.Type(JsonType.ARRAY)
    @JsonSchema.Description(
        "Only with `tag:kartverket.no,2026:validation-error`: every field that failed, so you can fix them all at once.",
    )
    val errors: List<FieldError>? = null,
) {
    companion object {
        fun of(type: ProblemType, status: HttpStatusCode, detail: String? = null, errors: List<FieldError>? = null) =
            ErrorResponse(type, type.title, status.value, detail, errors)
    }
}
