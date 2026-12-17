package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.client.AccessListMember as ClientAccessListMember
import no.kartverket.altinnmanagement.client.AccessListMemberPage as ClientAccessListMemberPage

@Serializable
@JsonSchema.Description("A member of one of the owner's access lists in Altinn.")
data class AccessListMember(
    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description(
        "The organisation's number, 9 digits. Left out when the member is not an organisation, which can only be added " +
            "outside this API.",
    )
    val organisationNumber: String? = null,

    @JsonSchema.Description("When the member was added, as Altinn writes it, like `2026-11-20T10:15:30.123456+00:00`.")
    val addedAt: String,
) {
    companion object {
        fun from(member: ClientAccessListMember) = AccessListMember(member.organisationNumber, member.addedAt)
    }
}

@Serializable
@JsonSchema.Description("One page of the members of one of the owner's access lists in Altinn.")
data class AccessListMemberPage(
    @JsonSchema.Description("Up to 100 members, in Altinn's order. Empty if the list has none.")
    val members: List<AccessListMember>,

    @JsonSchema.Type(JsonType.STRING)
    @JsonSchema.Description(
        "Send it as `pageToken` to get the next page. Left out on the last page. It stops working when the list changes.",
    )
    val nextPageToken: String? = null,
) {
    companion object {
        fun from(page: ClientAccessListMemberPage) = AccessListMemberPage(page.members.map(AccessListMember::from), page.nextPageToken)
    }
}
