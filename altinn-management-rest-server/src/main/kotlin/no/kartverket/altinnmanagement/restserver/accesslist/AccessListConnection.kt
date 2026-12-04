package no.kartverket.altinnmanagement.restserver.accesslist

import io.ktor.openapi.JsonSchema
import kotlinx.serialization.Serializable
import no.kartverket.altinnmanagement.client.AccessListConnection as ClientAccessListConnection

@Serializable
@JsonSchema.Description(
    "A connection between one of Kartverket's access lists and a resource. When the resource's access list mode is " +
        "`Enabled`, only the organisations on a connected list get access to it, for the actions given.",
)
data class AccessListConnection(
    @JsonSchema.Description("The id of the resource the list is connected to.")
    val resourceId: String,

    @JsonSchema.Description("The actions the list gives access to, like `read`. Empty when it is every action.")
    val actions: List<String>,

    @JsonSchema.Description("When the connection was made, as Altinn writes it, like `2026-11-20T10:15:30.123456+00:00`.")
    val createdAt: String,

    @JsonSchema.Description("When the connection's actions were last changed, as Altinn writes it.")
    val updatedAt: String,
) {
    companion object {
        fun from(connection: ClientAccessListConnection) = AccessListConnection(
            resourceId = connection.resourceId,
            actions = connection.actions,
            createdAt = connection.createdAt,
            updatedAt = connection.updatedAt,
        )
    }
}
