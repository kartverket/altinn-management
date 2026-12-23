package no.kartverket.altinnmanagement.client

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import no.kartverket.altinnmanagement.client.auth.AccessTokenProvider
import no.kartverket.altinnmanagement.client.exception.AccessListAlreadyExistsException
import no.kartverket.altinnmanagement.client.exception.AccessListChangedException
import no.kartverket.altinnmanagement.client.exception.AltinnException
import no.kartverket.altinnmanagement.client.exception.AltinnRejectedException
import no.kartverket.altinnmanagement.client.exception.InvalidPageTokenException
import no.kartverket.altinnmanagement.client.exception.ResourceAlreadyExistsException
import no.kartverket.altinnmanagement.client.exception.ResourceNotWithdrawnException
import no.kartverket.altinnmanagement.client.exception.UnknownOrganisationException
import no.kartverket.altinnmanagement.client.exception.UnsupportedPolicyException
import no.kartverket.altinnmanagement.client.http.Http
import no.kartverket.altinnmanagement.client.http.HttpMethod
import no.kartverket.altinnmanagement.client.http.OutgoingHttpClient
import no.kartverket.altinnmanagement.client.http.OutgoingRequest
import no.kartverket.altinnmanagement.client.http.OutgoingResponse
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * Reads Altinn's resources without a token, and changes them, and reads and changes the access lists of [owner], with a
 * token from [accessTokenProvider], such as a [no.kartverket.altinnmanagement.client.auth.MaskinportenAltinnTokenProvider].
 * A client that only reads resources needs none. It only acts on resources and access lists that [owner] owns, and
 * treats any other as missing.
 */
public class ResourceRegistryClient(
    platformBaseUrl: URI,
    private val httpClient: OutgoingHttpClient,
    public val owner: ResourceOwner,
    private val accessTokenProvider: AccessTokenProvider? = null,
) {
    private val platformBaseUrl = platformBaseUrl.toString()

    private val accessListPath = "/resourceregistry/api/v1/access-lists/${owner.orgCode}"

    public suspend fun getMaskinportenSchema(id: ResourceId): MaskinportenSchema? {
        val (_, resource) = getResource(id) ?: return null
        return if (resource.isMaskinportenSchema && resource.isOwnedBy(owner)) resource.toMaskinportenSchema(id) else null
    }

    public suspend fun getGenericAccessResource(id: ResourceId): GenericAccessResource? {
        val (_, resource) = getResource(id) ?: return null
        return if (resource.isGenericAccessResource && resource.isOwnedBy(owner)) resource.toGenericAccessResource(id) else null
    }

    /**
     * Replaces the content of the MaskinportenSchema with the id [id] by what [content] gives for the MaskinportenSchema
     * as Altinn has it, and keeps the rest of it as it is in Altinn. When [content] throws, nothing is changed. Returns
     * the MaskinportenSchema as it was sent to Altinn, or null when the owner has no MaskinportenSchema with this id.
     * Throws [AltinnRejectedException] when Altinn would not take the change, and [IllegalStateException] when this
     * client has no [AccessTokenProvider].
     */
    public suspend fun updateMaskinportenSchema(
        id: ResourceId,
        content: (MaskinportenSchema) -> MaskinportenSchemaContent,
    ): MaskinportenSchema? = change(id, AltinnResource::isMaskinportenSchema) { json, resource ->
        json.withContent(content(resource.toMaskinportenSchema(id)))
    }?.toMaskinportenSchema(id)

    /** Altinn does not let a resource be deleted in production, so it is made neither delegable nor visible instead. */
    public suspend fun withdrawMaskinportenSchema(id: ResourceId): MaskinportenSchema? =
        change(id, AltinnResource::isMaskinportenSchema) { json, _ -> json.withdrawn() }?.toMaskinportenSchema(id)

    /**
     * Undoes a withdrawal. Altinn keeps no record of the status the resource had before, so it gets `Completed`. Gives
     * the resource without changing it when it is already in the state a restore would leave it in, so a retry succeeds.
     * Throws [ResourceNotWithdrawnException], and changes nothing, when the resource is in any other state.
     */
    public suspend fun restoreMaskinportenSchema(id: ResourceId): MaskinportenSchema? =
        change(id, AltinnResource::isMaskinportenSchema) { json, resource -> restored(id, json, resource, delegable = true) }
            ?.toMaskinportenSchema(id)

    /**
     * Keeps the rest of the resource as it is. Null when the owner has no MaskinportenSchema [id]. Throws
     * [AltinnRejectedException] when Altinn would not take the change, and [IllegalStateException] when this client has
     * no [AccessTokenProvider].
     */
    public suspend fun setMaskinportenSchemaAccessListMode(id: ResourceId, mode: AccessListMode): MaskinportenSchema? =
        change(id, AltinnResource::isMaskinportenSchema) { json, _ -> json.withAccessListMode(mode) }?.toMaskinportenSchema(id)

    /**
     * Replaces the content of the GenericAccessResource with the id [id] by what [content] gives for the resource as
     * Altinn has it, and keeps the rest of it as it is in Altinn, such as its resource references and access list mode.
     * When [content] throws, nothing is changed. Returns the GenericAccessResource as it was sent to Altinn, or null when
     * the owner has no GenericAccessResource with this id. Throws [AltinnRejectedException] when Altinn would not take
     * the change, and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun updateGenericAccessResource(
        id: ResourceId,
        content: (GenericAccessResource) -> GenericAccessResourceContent,
    ): GenericAccessResource? = change(id, AltinnResource::isGenericAccessResource) { json, resource ->
        json.withContent(content(resource.toGenericAccessResource(id)))
    }?.toGenericAccessResource(id)

    /** Altinn does not let a resource be deleted in production, so it is made neither delegable nor visible instead. */
    public suspend fun withdrawGenericAccessResource(id: ResourceId): GenericAccessResource? =
        change(id, AltinnResource::isGenericAccessResource) { json, _ -> json.withdrawn() }?.toGenericAccessResource(id)

    /**
     * Undoes a withdrawal. Altinn keeps no record of the status the resource had before, so it gets `Completed`, or
     * whether it was delegable, so the caller says. Gives the resource without changing it when it is already in the
     * state a restore with this [delegable] would leave it in, so a retry succeeds. Throws
     * [ResourceNotWithdrawnException], and changes nothing, when the resource is in any other state.
     */
    public suspend fun restoreGenericAccessResource(id: ResourceId, delegable: Boolean): GenericAccessResource? =
        change(id, AltinnResource::isGenericAccessResource) { json, resource -> restored(id, json, resource, delegable) }
            ?.toGenericAccessResource(id)

    // Restoring a resource that is under development or deprecated would make it Completed, visible and delegable
    private fun restored(id: ResourceId, json: JsonObject, resource: AltinnResource, delegable: Boolean): JsonObject? = when {
        resource.status == ResourceStatus.WITHDRAWN.value -> json.restored(delegable)
        resource.status == ResourceStatus.COMPLETED.value && resource.visible == true && resource.delegable == delegable -> null
        else -> throw ResourceNotWithdrawnException(id, resource.status)
    }

    /**
     * Keeps the rest of the resource as it is. Null when the owner has no GenericAccessResource [id]. Throws
     * [AltinnRejectedException] when Altinn would not take the change, and [IllegalStateException] when this client has
     * no [AccessTokenProvider].
     */
    public suspend fun setGenericAccessResourceAccessListMode(id: ResourceId, mode: AccessListMode): GenericAccessResource? =
        change(id, AltinnResource::isGenericAccessResource) { json, _ -> json.withAccessListMode(mode) }?.toGenericAccessResource(id)

    private suspend fun change(
        id: ResourceId,
        isType: (AltinnResource) -> Boolean,
        change: (JsonObject, AltinnResource) -> JsonObject?,
    ): AltinnResource? {
        val tokens = tokens()
        val (json, resource) = getResource(id) ?: return null
        if (!isType(resource) || !resource.isOwnedBy(owner)) return null
        val changed = change(json, resource) ?: return resource
        val request = OutgoingRequest(
            method = HttpMethod.PUT,
            url = resourceUrl(id),
            headers = mapOf("Content-Type" to "application/json"),
            body = changed.toString().encodeToByteArray(),
        )
        sendWrite(tokens, request) { it == 200 }
        return Http.json.decodeFromJsonElement(AltinnResource.serializer(), changed)
    }

    public suspend fun listMaskinportenSchemas(): List<MaskinportenSchema> =
        search(MASKINPORTEN_SCHEMA) { id, resource -> resource.toMaskinportenSchema(id) }

    public suspend fun listGenericAccessResources(): List<GenericAccessResource> =
        search(GENERIC_ACCESS_RESOURCE) { id, resource -> resource.toGenericAccessResource(id) }

    private suspend fun <T> search(resourceType: String, convert: (ResourceId, AltinnResource) -> T): List<T> {
        val request = OutgoingRequest(
            method = HttpMethod.GET,
            url = Http.url(
                platformBaseUrl,
                "$RESOURCE_PATH/search?organizationId=${owner.organisationNumber}&resourceType=$resourceType",
            ),
            headers = mapOf("Accept" to "application/json"),
        )
        val response = Http.sendExpectingOk(httpClient, request, TARGET, ::AltinnException)
        val body = response.body.decodeToString()
        return try {
            Http.json.decodeFromString(ListSerializer(AltinnResource.serializer()), body).map { resource ->
                val id = requireNotNull(resource.identifier) { "A resource has no identifier" }
                convert(ResourceId.of(id), resource)
            }
        } catch (e: IllegalArgumentException) {
            throw AltinnException("Failed to parse the resources from $TARGET: ${e.message}", response.statusCode, body, e)
        }
    }

    /**
     * Creates the resource in Altinn, owned by [owner], and returns it as it was sent. Altinn answers a create
     * without the resource, so the result holds the values this client sets, not ones read back from Altinn. Throws
     * [ResourceAlreadyExistsException] when Altinn has a resource with this id, [AltinnRejectedException] when Altinn
     * would not take it, [IllegalArgumentException] when the id is one of Altinn's routes (see
     * [ResourceId.isFixedRoute]), and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun createMaskinportenSchema(schema: NewMaskinportenSchema): MaskinportenSchema {
        val resource = newAltinnResource(schema, owner)
        create(resource, schema.resourceId)
        return resource.toMaskinportenSchema(schema.resourceId)
    }

    /**
     * Creates the resource in Altinn, owned by [owner], and returns it as it was sent. Altinn answers a create
     * without the resource, so the result holds the values this client sets, not ones read back from Altinn. Throws
     * [ResourceAlreadyExistsException] when Altinn has a resource with this id, [AltinnRejectedException] when Altinn
     * would not take it, [IllegalArgumentException] when the id is one of Altinn's routes (see
     * [ResourceId.isFixedRoute]), and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun createGenericAccessResource(resource: NewGenericAccessResource): GenericAccessResource {
        val altinnResource = newAltinnResource(resource, owner)
        create(altinnResource, resource.resourceId)
        return altinnResource.toGenericAccessResource(resource.resourceId)
    }

    private suspend fun create(resource: AltinnResource, id: ResourceId) {
        // Altinn takes such an id, but the resource could then never be read or changed, and Altinn does not delete it
        require(!id.isFixedRoute) { "Expected an id that is not one of Altinn's routes, but was \"$id\"" }
        val tokens = tokens()
        val request = OutgoingRequest(
            method = HttpMethod.POST,
            url = Http.url(platformBaseUrl, RESOURCE_PATH),
            headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            body = Http.json.encodeToString(AltinnResource.serializer(), resource).encodeToByteArray(),
        )
        try {
            sendWrite(tokens, request) { it == 201 }
        } catch (e: AltinnException) {
            if (e.statusCode == 409) throw ResourceAlreadyExistsException(id, e.responseBody.orEmpty())
            throw e
        }
    }

    /**
     * Gives the owner's MaskinportenSchema [id] the policy every MaskinportenSchema gets, in place of any policy it
     * has. Returns false, and changes nothing, when Altinn has no MaskinportenSchema of the owner's with this id.
     * Throws [AltinnRejectedException] when Altinn would not take the policy, and [IllegalStateException] when this
     * client has no [AccessTokenProvider].
     */
    public suspend fun setMaskinportenSchemaPolicy(id: ResourceId): Boolean =
        setPolicy(id, MASKINPORTEN_SCHEMA, maskinportenSchemaPolicy(id))

    /**
     * Gives the owner's GenericAccessResource [id] the policy [policy], in place of any policy it has. Returns the
     * policy's new ETag, or null, and changes nothing, when Altinn has no GenericAccessResource of the owner's with
     * this id. Throws [AltinnRejectedException] when Altinn would not take the policy, and [IllegalStateException] when
     * this client has no [AccessTokenProvider].
     */
    public suspend fun setGenericAccessResourcePolicy(id: ResourceId, policy: GenericAccessResourcePolicy): String? {
        val xml = genericAccessResourcePolicy(id, policy)
        return if (setPolicy(id, GENERIC_ACCESS_RESOURCE, xml)) policyETag(xml.encodeToByteArray()) else null
    }

    /**
     * Returns the policy of the owner's GenericAccessResource [id], or null when Altinn has no GenericAccessResource of
     * the owner's with this id, or it has no policy yet. Throws [UnsupportedPolicyException] when the policy has parts
     * that [GenericAccessResourcePolicy] cannot hold.
     */
    public suspend fun getGenericAccessResourcePolicy(id: ResourceId): Versioned<GenericAccessResourcePolicy>? =
        readPolicy(id)?.let { Versioned(parseGenericAccessResourcePolicy(id, it), policyETag(it)) }

    /**
     * Returns the ETag that [getGenericAccessResourcePolicy] gives for the policy of [id], also when the policy has
     * parts that [GenericAccessResourcePolicy] cannot hold, or null when there is no policy to get.
     */
    public suspend fun getGenericAccessResourcePolicyETag(id: ResourceId): String? = readPolicy(id)?.let(::policyETag)

    private suspend fun readPolicy(id: ResourceId): ByteArray? {
        val (_, resource) = getResource(id) ?: return null
        if (resource.resourceType != GENERIC_ACCESS_RESOURCE || !resource.isOwnedBy(owner)) return null
        val request = OutgoingRequest(HttpMethod.GET, Http.url(platformBaseUrl, "$RESOURCE_PATH/${id.value}/policy"), mapOf("Accept" to "text/xml"))
        val response = try {
            Http.sendExpectingOk(httpClient, request, TARGET, ::AltinnException)
        } catch (e: AltinnException) {
            if (e.statusCode == 404) return null
            throw e
        }
        return response.body
    }

    private suspend fun setPolicy(id: ResourceId, resourceType: String, policy: String): Boolean {
        val tokens = tokens()
        val (_, resource) = getResource(id) ?: return false
        // Without this check, the policy could replace the one on another kind of resource of the owner's
        if (resource.resourceType != resourceType || !resource.isOwnedBy(owner)) return false
        val boundary = generateSequence(POLICY_BOUNDARY) { "$POLICY_BOUNDARY${UUID.randomUUID()}" }.first { it !in policy }
        val request = OutgoingRequest(
            method = HttpMethod.PUT,
            url = Http.url(platformBaseUrl, "$RESOURCE_PATH/${id.value}/policy"),
            headers = mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"),
            body = policyFormData(policy, boundary),
        )
        sendWrite(tokens, request) { it == 201 }
        return true
    }

    /**
     * The owner's access lists, from every page Altinn gives. Throws [IllegalStateException] when this client has no
     * [AccessTokenProvider], since Altinn gives access lists only with a token.
     */
    public suspend fun listAccessLists(): List<AccessList> = readAccessLists(emptyList()).map { it.toAccessList() }

    /**
     * The owner's access lists that are connected to [resource], from every page Altinn gives. Throws
     * [IllegalStateException] when this client has no [AccessTokenProvider], since Altinn gives access lists only with
     * a token.
     */
    public suspend fun listAccessLists(resource: ResourceId): List<AccessList> {
        // Altinn gives every list, with only its connections to this resource, so a list with none is not connected
        val query = listOf("include" to "resources", "resource" to resource.value)
        return readAccessLists(query)
            .filter { !it.resourceConnections.isNullOrEmpty() }
            .map { it.toAccessList() }
    }

    // The next page is asked for with the same query, since Altinn's link to it leaves out include and resource
    private suspend fun readAccessLists(query: List<Pair<String, String>>): List<AltinnAccessList> {
        val tokens = tokens()
        val lists = mutableListOf<AltinnAccessList>()
        var pageToken: String? = null
        do {
            val parameters = query + listOfNotNull(pageToken?.let { "token" to it })
            val encoded = parameters.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, Charsets.UTF_8)}" }
            val path = if (encoded.isEmpty()) accessListPath else "$accessListPath?$encoded"
            val response = readWithToken(tokens, Http.url(platformBaseUrl, path))
            if (response.statusCode != 200) throw failed(response)
            val page = parse(response, AltinnAccessListPage.serializer())
            lists += page.data
            pageToken = page.links.next?.let { nextPageToken(it, response) }
        } while (pageToken != null)
        return lists
    }

    /**
     * The owner's access list [id] with the ETag of this version of it, or null when the owner has none with this id.
     * Throws [IllegalStateException] when this client has no [AccessTokenProvider], since Altinn gives access lists only
     * with a token.
     */
    public suspend fun getAccessList(id: String): Versioned<AccessList>? {
        val tokens = tokens()
        val response = readWithToken(tokens, accessListUrl(id))
        if (response.statusCode == 404) return null
        if (response.statusCode != 200) throw failed(response)
        return versionedAccessList(response)
    }

    /**
     * Creates the owner's access list [id] in Altinn and returns it as Altinn has it. Throws
     * [AccessListAlreadyExistsException] when the owner has a list with this id, [AltinnRejectedException] when Altinn
     * would not take it, and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun createAccessList(id: String, name: String, description: String?): AccessList {
        val response = putAccessList(id, name, description, "If-None-Match" to "*")
        if (response.statusCode == 412) throw AccessListAlreadyExistsException(id, response.statusCode, response.body.decodeToString())
        return parse(response, AltinnAccessList.serializer()).toAccessList()
    }

    /**
     * Replaces the name and description of the owner's access list [id] if it is still the version [ifMatch] names, an
     * ETag from [getAccessList] or from this function. Returns the list as Altinn has it after the change, or null when
     * the owner has no list with this id. A [description] that is null empties it. Altinn checks the version and
     * makes the change as one step, so a change someone else makes in between is never overwritten. Throws
     * [AccessListChangedException] when the list is no longer that version, [AltinnRejectedException] when Altinn would
     * not take the change, and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun updateAccessList(id: String, name: String, description: String?, ifMatch: String): Versioned<AccessList>? {
        val altinnETag = altinnETag(ifMatch) ?: return missingOrChanged(id)
        val response = try {
            putAccessList(id, name, description, "If-Match" to altinnETag)
        } catch (e: AltinnRejectedException) {
            // Altinn answers 400 to an ETag it could not have given, which is no version of the list either
            if (e.reasons.any { INVALID_IF_MATCH in it }) return missingOrChanged(id)
            throw e
        }
        if (response.statusCode == 412) return missingOrChanged(id)
        return versionedAccessList(response)
    }

    // Altinn answers 412 both when the list is missing and when it is another version
    private suspend fun missingOrChanged(id: String): Nothing? {
        getAccessList(id) ?: return null
        throw AccessListChangedException(id, 412, "")
    }

    private fun versionedAccessList(response: OutgoingResponse): Versioned<AccessList> {
        val list = parse(response, AltinnAccessList.serializer()).toAccessList()
        val etag = response.header("ETag")?.let(::strongETag)
            ?: throw AltinnException("$TARGET gave an access list without a weak ETag", response.statusCode, response.body.decodeToString())
        return Versioned(list, etag)
    }

    /**
     * Deletes the owner's access list [id] and returns it as it was, or null when the owner has no list with this id.
     * Throws [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun deleteAccessList(id: String): AccessList? {
        val tokens = tokens()
        val request = OutgoingRequest(HttpMethod.DELETE, accessListUrl(id), mapOf("Accept" to "application/json"))
        val response = sendWrite(tokens, request) { it == 200 || it == 204 }
        if (response.statusCode == 204) return null
        return parse(response, AltinnAccessList.serializer()).toAccessList()
    }

    /**
     * One page of the members of the owner's access list [id], the first when [pageToken] is null, or null when
     * the owner has no list with this id. Throws [InvalidPageTokenException] when Altinn will not take [pageToken],
     * and [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun listAccessListMembers(id: String, pageToken: String? = null): AccessListMemberPage? {
        val tokens = tokens()
        val query = pageToken?.let { "?token=${URLEncoder.encode(it, Charsets.UTF_8)}" }.orEmpty()
        val response = readWithToken(tokens, URI("${membersUrl(id)}$query"))
        if (response.statusCode == 404) return null
        // A token Altinn cannot read gives 400, and one from before the list changed gives 412
        if (pageToken != null && response.statusCode in listOf(400, 412)) {
            throw InvalidPageTokenException(response.statusCode, response.body.decodeToString())
        }
        if (response.statusCode != 200) throw failed(response)
        val page = parse(response, AltinnAccessListMemberPage.serializer())
        return AccessListMemberPage(page.data.map { it.toAccessListMember() }, page.links.next?.let { nextPageToken(it, response) })
    }

    /**
     * Adds the organisation to the owner's access list [id], doing nothing when it is already on it. Returns false when
     * the owner has no list with this id. Throws [UnknownOrganisationException] when Altinn does not know the
     * organisation, [AltinnRejectedException] when Altinn would not take the change, and [IllegalStateException] when
     * this client has no [AccessTokenProvider].
     */
    public suspend fun addAccessListMember(id: String, organisationNumber: String): Boolean =
        changeMember(HttpMethod.POST, id, organisationNumber)

    /**
     * Removes the organisation from the owner's access list [id], doing nothing when it is not on it. Returns false
     * when the owner has no list with this id. Throws [UnknownOrganisationException] when Altinn does not know the
     * organisation, [AltinnRejectedException] when Altinn would not take the change, and [IllegalStateException] when
     * this client has no [AccessTokenProvider].
     */
    public suspend fun removeAccessListMember(id: String, organisationNumber: String): Boolean =
        changeMember(HttpMethod.DELETE, id, organisationNumber)

    // Altinn answers with the members after the change, which is left unread
    private suspend fun changeMember(method: HttpMethod, id: String, organisationNumber: String): Boolean {
        val tokens = tokens()
        val members = AltinnAccessListMembers(listOf("$ORGANISATION_NUMBER_URN:$organisationNumber"))
        val request = OutgoingRequest(
            method = method,
            url = membersUrl(id),
            headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            body = Http.json.encodeToString(AltinnAccessListMembers.serializer(), members).encodeToByteArray(),
        )
        val response = try {
            sendWrite(tokens, request) { it == 200 || it == 404 }
        } catch (e: AltinnRejectedException) {
            if (errorCode(e.responseBody) == PARTY_NOT_FOUND) throw UnknownOrganisationException(e.statusCode, e.responseBody)
            throw e
        }
        return response.statusCode == 200
    }

    private fun membersUrl(id: String) = URI("${accessListUrl(id)}/members")

    /**
     * The resources the owner's access list [id] is connected to, from every page Altinn gives, or null when the owner
     * has no list with this id. Throws [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun listAccessListConnections(id: String): List<AccessListConnection>? {
        val tokens = tokens()
        val connections = mutableListOf<AccessListConnection>()
        var pageToken: String? = null
        do {
            val query = pageToken?.let { "?token=${URLEncoder.encode(it, Charsets.UTF_8)}" }.orEmpty()
            val response = readWithToken(tokens, URI("${connectionsUrl(id)}$query"))
            if (response.statusCode == 404 && pageToken == null) return null
            if (response.statusCode != 200) throw failed(response)
            val page = parse(response, AltinnResourceConnectionPage.serializer())
            connections += page.data.map { it.toConnection() }
            pageToken = page.links.next?.let { nextPageToken(it, response) }
        } while (pageToken != null)
        return connections
    }

    /**
     * Connects the owner's access list [id] to the owner's resource [resource] for the [actions], or for every action
     * when there are none. A connection that is there already gets these actions in place of its own. Returns the
     * connection as Altinn has it, or null when the owner has no list or no resource with these ids. Throws
     * [AltinnRejectedException] when Altinn would not take it, and [IllegalStateException] when this client has no
     * [AccessTokenProvider].
     */
    public suspend fun connectAccessList(id: String, resource: ResourceId, actions: List<String>): AccessListConnection? {
        val tokens = tokens()
        val request = OutgoingRequest(
            method = HttpMethod.PUT,
            url = connectionUrl(id, resource),
            headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            body = Http.json.encodeToString(AltinnConnectionContent.serializer(), AltinnConnectionContent(actions)).encodeToByteArray(),
        )
        // Altinn checks the resource before the list: 400 when it has no such resource, 403 when another owner has it
        val response = try {
            sendWrite(tokens, request) { it == 200 || it == 404 }
        } catch (e: AltinnRejectedException) {
            if (errorCode(e.responseBody) == RESOURCE_NOT_FOUND) return null
            throw e
        } catch (e: AltinnException) {
            if (errorCode(e.responseBody) == RESOURCE_OF_ANOTHER_OWNER) return null
            throw e
        }
        if (response.statusCode == 404) return null
        return parse(response, AltinnResourceConnection.serializer()).toConnection()
    }

    /**
     * Removes the connection between the owner's access list [id] and the resource [resource], and returns it as it
     * was, or null when there is no such connection or the owner has no list with this id. Throws
     * [IllegalStateException] when this client has no [AccessTokenProvider].
     */
    public suspend fun disconnectAccessList(id: String, resource: ResourceId): AccessListConnection? {
        val tokens = tokens()
        val request = OutgoingRequest(HttpMethod.DELETE, connectionUrl(id, resource), mapOf("Accept" to "application/json"))
        // 204 when the list has no connection to the resource, 404 when there is no list
        val response = sendWrite(tokens, request) { it == 200 || it == 204 || it == 404 }
        if (response.statusCode != 200) return null
        return parse(response, AltinnResourceConnection.serializer()).toConnection()
    }

    private fun connectionsUrl(id: String) = URI("${accessListUrl(id)}/resource-connections")

    private fun connectionUrl(id: String, resource: ResourceId) = URI("${connectionsUrl(id)}/${resource.value}")

    // Altinn's PUT both creates and changes, so the condition says which one it may do, and on which version. When the
    // condition fails, Altinn answers 412 and changes nothing
    private suspend fun putAccessList(id: String, name: String, description: String?, condition: Pair<String, String>): OutgoingResponse {
        val tokens = tokens()
        val content = AltinnAccessListContent(name, description.orEmpty())
        val request = OutgoingRequest(
            method = HttpMethod.PUT,
            url = accessListUrl(id),
            headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json", condition),
            body = Http.json.encodeToString(AltinnAccessListContent.serializer(), content).encodeToByteArray(),
        )
        return sendWrite(tokens, request) { it == 200 || it == 412 }
    }

    private fun accessListUrl(id: String): URI {
        val segment = URLEncoder.encode(id, Charsets.UTF_8).replace("+", "%20")
        return Http.url(platformBaseUrl, "$accessListPath/$segment")
    }

    private suspend fun readWithToken(tokens: AccessTokenProvider, url: URI): OutgoingResponse {
        val token = tokens.accessToken()
        val headers = mapOf("Accept" to "application/json", "Authorization" to "Bearer ${token.value}")
        val response = Http.send(httpClient, OutgoingRequest(HttpMethod.GET, url, headers), TARGET, ::AltinnException)
        if (response.statusCode == 401) tokens.refused(token)
        return response
    }

    // Altinn's link to the next page is absolute, so only its token is taken, and the token never goes to another host
    private fun nextPageToken(next: String, response: OutgoingResponse): String {
        val query = runCatching { URI(next).rawQuery }.getOrNull().orEmpty()
        val token = query.split('&').firstOrNull { it.startsWith("token=") }?.substringAfter('=')
        return token?.let { URLDecoder.decode(it, Charsets.UTF_8) }
            ?: throw AltinnException("$TARGET gave a next page without a token: $next", response.statusCode, response.body.decodeToString())
    }

    private fun <T> parse(response: OutgoingResponse, serializer: KSerializer<T>): T {
        val body = response.body.decodeToString()
        return try {
            Http.json.decodeFromString(serializer, body)
        } catch (e: IllegalArgumentException) {
            throw AltinnException("Failed to parse the answer from $TARGET: ${e.message}", response.statusCode, body, e)
        }
    }

    private fun failed(response: OutgoingResponse) =
        AltinnException("$TARGET responded ${response.statusCode}", response.statusCode, response.body.decodeToString())

    private fun tokens(): AccessTokenProvider =
        checkNotNull(accessTokenProvider) { "Changing a resource or using an access list needs an AccessTokenProvider" }

    // A rejection is about what was sent. Any other 401 means Altinn did not take the token, so the next call gets a new one
    private suspend fun sendWrite(tokens: AccessTokenProvider, request: OutgoingRequest, isSuccess: (Int) -> Boolean): OutgoingResponse {
        val token = tokens.accessToken()
        val headers = request.headers + ("Authorization" to "Bearer ${token.value}")
        val response = Http.send(httpClient, OutgoingRequest(request.method, request.url, headers, request.body), TARGET, ::AltinnException)
        if (isSuccess(response.statusCode)) return response
        val e = AltinnException("$TARGET responded ${response.statusCode}", response.statusCode, response.body.decodeToString())
        rejection(e)?.let { throw it }
        if (e.statusCode == 401) tokens.refused(token)
        throw e
    }

    // Whole, since a change must send back what this client does not read
    private suspend fun getResource(id: ResourceId): Pair<JsonObject, AltinnResource>? {
        if (id.isFixedRoute) return null
        val request = OutgoingRequest(HttpMethod.GET, resourceUrl(id), mapOf("Accept" to "application/json"))
        val response = try {
            Http.sendExpectingOk(httpClient, request, TARGET, ::AltinnException)
        } catch (e: AltinnException) {
            if (e.statusCode == 404) return null
            throw e
        }
        val body = response.body.decodeToString()
        return try {
            val json = Http.json.parseToJsonElement(body).jsonObject
            json to Http.json.decodeFromJsonElement(AltinnResource.serializer(), json)
        } catch (e: IllegalArgumentException) {
            throw AltinnException("Failed to parse the resource from $TARGET: ${e.message}", response.statusCode, body, e)
        }
    }

    private fun resourceUrl(id: ResourceId) = Http.url(platformBaseUrl, "$RESOURCE_PATH/${id.value}")

    internal companion object {
        const val RESOURCE_PATH = "/resourceregistry/api/v1/resource"

        private const val TARGET = "Altinn Resource Registry"

        private const val PARTY_NOT_FOUND = "RR-00001"

        private const val RESOURCE_NOT_FOUND = "RR-00002"

        private const val RESOURCE_OF_ANOTHER_OWNER = "RR-00004"

        private fun errorCode(body: String?): String? {
            val json = body?.let { runCatching { Http.json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
            return (json?.get("code") as? JsonPrimitive)?.content
        }

        /**
         * Altinn answers 400 to a resource it will not take, and 401 with `InvalidPrefix` to scopes that do not start
         * with one of the owner's prefixes. Any other error is not about the resource.
         */
        private fun rejection(e: AltinnException): AltinnRejectedException? {
            val body = e.responseBody?.let { runCatching { Http.json.parseToJsonElement(it) }.getOrNull() }
            val errors = (body as? JsonObject)?.get("errors") as? JsonObject
            val isRejected = e.statusCode == 400 || (e.statusCode == 401 && errors?.containsKey("InvalidPrefix") == true)
            if (!isRejected) return null

            // Altinn answers with ProblemDetails, whose errors are messages by field, or with a JSON string
            val reasons = errors?.map { (field, messages) -> "$field: ${texts(messages).joinToString(", ")}" }
                ?: listOfNotNull((body as? JsonPrimitive)?.content)
            return AltinnRejectedException(reasons, e.statusCode, e.responseBody)
        }

        private fun texts(element: JsonElement): List<String> =
            (element as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
    }
}

// A policy can hold any text, so a boundary it contains is swapped for one with a random end, short enough for MIME
private const val POLICY_BOUNDARY = "AltinnManagementPolicyBoundary"

// Altinn takes the policy as a file in the form field policyFile
private fun policyFormData(policy: String, boundary: String): ByteArray = (
    "--$boundary\r\n" +
        "Content-Disposition: form-data; name=\"policyFile\"; filename=\"policy.xml\"\r\n" +
        "Content-Type: application/xml\r\n" +
        "\r\n" +
        policy + "\r\n" +
        "--$boundary--\r\n"
    ).encodeToByteArray()

// Altinn's ETags for an access list are weak, as W/"...", and it takes only weak ones in If-Match. They name a version
// of the whole list, members and connections included, so the same one always comes with the same list, and this
// client gives them as strong ones, which is what If-Match compares
private val QUOTED_TAG = Regex("\"[^\"]*\"")

private fun strongETag(altinnETag: String): String? = altinnETag.trim().removePrefix("W/").takeIf { QUOTED_TAG.matches(it) }

private fun altinnETag(etag: String): String? = etag.trim().takeIf { QUOTED_TAG.matches(it) }?.let { "W/$it" }

// The start of Altinn's message for an If-Match it cannot read, from its RequestConditionCollection model binder
private const val INVALID_IF_MATCH = "Invalid If-Match header"
