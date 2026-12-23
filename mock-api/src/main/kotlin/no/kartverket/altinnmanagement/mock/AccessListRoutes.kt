package no.kartverket.altinnmanagement.mock

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

private const val ACCESS_LIST_PATH = "/resourceregistry/api/v1/access-lists"

private val READ_SCOPES = setOf(
    "altinn:resourceregistry/resource.admin",
    "altinn:resourceregistry/accesslist.read",
    "altinn:resourceregistry/accesslist.write",
    "altinn:resourceregistry/pdp:accesslist.read",
)

// These may read any owner's lists
private val OWNER_EXEMPT_SCOPES = setOf("altinn:resourceregistry/resource.admin", "altinn:resourceregistry/pdp:accesslist.read")

/**
 * Altinn's routes to read, create, change and delete access lists, to read and change their members and to read and
 * change the resources they are connected to. Unlike resources, they need an Altinn token for the owner in the path,
 * with one of [READ_SCOPES] to read and one of [WRITE_SCOPES] to change. The mock's tokens are all Acme's, so
 * the owner must be `acme`.
 */
fun Route.accessLists(lists: AccessLists, registry: ResourceRegistry, tokens: Tokens) {
    get("$ACCESS_LIST_PATH/{owner}") {
        val owner = call.reader(tokens) ?: return@get
        val from = call.query("token")?.let { raw ->
            decodeToken(raw) ?: return@get call.validationProblem(mapOf("token" to listOf("The value '$raw' is not valid.")))
        }
        // Altinn gives each list only its connection to the resource asked for, and its actions only with resource-actions
        val includes = call.query("include")?.split(',')?.map { it.trim() }.orEmpty()
        val withActions = "resource-actions" in includes
        val withConnections = withActions || "resources" in includes
        val resource = call.query("resource")
        if (withConnections && resource == null) {
            return@get call.altinnValidationProblem(
                "RR.VLD-00002",
                "Resource identifier is required when including resource connections.",
                "/\$QUERY/include",
                "/\$QUERY/resource",
            )
        }
        val (page, next) = if (owner == OWNER_ORG_CODE) lists.page(from) else emptyList<Nothing>() to null
        val data = if (!withConnections) {
            page
        } else {
            page.map { list ->
                val connections = lists.connections.to(list.getValue("identifier").jsonPrimitive.content, resource!!, withActions)
                JsonObject(list + ("resourceConnections" to JsonArray(connections)))
            }
        }
        val body = buildJsonObject {
            // Altinn leaves out a null, so the last page has no next
            putJsonObject("links") { next?.let { put("next", call.nextPageUrl("$ACCESS_LIST_PATH/$owner", it)) } }
            put("data", JsonArray(data))
        }
        call.respondJson(HttpStatusCode.OK, body)
    }

    get("$ACCESS_LIST_PATH/{owner}/{identifier}") {
        val owner = call.reader(tokens) ?: return@get
        val list = if (owner == OWNER_ORG_CODE) lists.get(call.pathParameters["identifier"]!!) else null
        if (list == null) return@get call.notFound()
        call.response.header(HttpHeaders.ETag, etag(lists.version(call.pathParameters["identifier"]!!)!!))
        call.respondJson(HttpStatusCode.OK, list)
    }

    get("$ACCESS_LIST_PATH/{owner}/{identifier}/members") {
        val owner = call.reader(tokens) ?: return@get
        val id = call.pathParameters["identifier"]!!
        if (owner != OWNER_ORG_CODE || lists.get(id) == null) return@get call.notFound()
        val from = call.query("token")?.let { raw ->
            decodeToken(raw) ?: return@get call.validationProblem(mapOf("token" to listOf("The value '$raw' is not valid.")))
        }
        call.respondMembers(lists.members, owner, id, from)
    }

    // Without a condition Altinn creates the list or changes it. If-Match lets it only change one, of a version it
    // names or of any for *, and If-None-Match: * lets it only create one
    put("$ACCESS_LIST_PATH/{owner}/{identifier}") {
        val owner = call.listWriter(tokens) ?: return@put
        val condition = call.listCondition() ?: return@put
        val (name, description) = call.receiveListContent() ?: return@put
        val (list, version) = lists.put(owner, call.pathParameters["identifier"]!!, name, description, condition)
            ?: return@put call.preconditionFailed()
        call.response.header(HttpHeaders.ETag, etag(version))
        call.respondJson(HttpStatusCode.OK, list)
    }

    delete("$ACCESS_LIST_PATH/{owner}/{identifier}") {
        call.listWriter(tokens) ?: return@delete
        val list = lists.delete(call.pathParameters["identifier"]!!) ?: return@delete call.respond(HttpStatusCode.NoContent)
        call.respondJson(HttpStatusCode.OK, list)
    }

    post("$ACCESS_LIST_PATH/{owner}/{identifier}/members") { changeMembers(lists, tokens, AccessListMembers::add) }

    delete("$ACCESS_LIST_PATH/{owner}/{identifier}/members") { changeMembers(lists, tokens, AccessListMembers::remove) }

    get("$ACCESS_LIST_PATH/{owner}/{identifier}/resource-connections") {
        val owner = call.reader(tokens) ?: return@get
        val id = call.pathParameters["identifier"]!!
        if (owner != OWNER_ORG_CODE || lists.get(id) == null) return@get call.notFound()
        val from = call.query("token")?.let { raw ->
            decodeToken(raw) ?: return@get call.validationProblem(mapOf("token" to listOf("The value '$raw' is not valid.")))
        }
        val (page, next) = lists.connections.page(id, from)
        val body = buildJsonObject {
            putJsonObject("links") { next?.let { put("next", call.nextPageUrl("$ACCESS_LIST_PATH/$owner/$id/resource-connections", it)) } }
            put("data", JsonArray(page))
        }
        call.respondJson(HttpStatusCode.OK, body)
    }

    // Altinn reads the body, then checks the resource against the token's organisation, which is the list's owner here,
    // and only then looks for the list
    put("$ACCESS_LIST_PATH/{owner}/{identifier}/resource-connections/{resourceIdentifier}") {
        val owner = call.listWriter(tokens) ?: return@put
        val actions = call.receiveActionFilters() ?: return@put
        val resource = call.pathParameters["resourceIdentifier"]!!
        val resourceOwner = registry.get(resource)?.let(::orgCode)
            ?: return@put call.altinnProblem(HttpStatusCode.BadRequest, "RR-00002", "One or more resource references not found.")
        val isExempt = call.bearerClaims(tokens)!!.scopes().any { it in OWNER_EXEMPT_SCOPES }
        if (!resourceOwner.equals(owner, ignoreCase = true) && !isExempt) {
            return@put call.altinnProblem(
                HttpStatusCode.Forbidden,
                "RR-00004",
                "Cannot create a access-list connection to a resource not owned by the same service-owner as the access-list.",
            )
        }
        val id = call.pathParameters["identifier"]!!
        if (lists.get(id) == null) return@put call.notFound()
        val (connection, changed) = lists.connections.upsert(id, resource, actions)
        if (changed) lists.changed(id)
        call.respondJson(HttpStatusCode.OK, connection)
    }

    delete("$ACCESS_LIST_PATH/{owner}/{identifier}/resource-connections/{resourceIdentifier}") {
        call.listWriter(tokens) ?: return@delete
        val id = call.pathParameters["identifier"]!!
        if (lists.get(id) == null) return@delete call.notFound()
        val removed = lists.connections.remove(id, call.pathParameters["resourceIdentifier"]!!)
            ?: return@delete call.respond(HttpStatusCode.NoContent)
        lists.changed(id)
        call.respondJson(HttpStatusCode.OK, removed)
    }
}

// Altinn checks the count first, then the list, then looks every party up, and changes nothing when one is unknown
private suspend fun RoutingContext.changeMembers(
    lists: AccessLists,
    tokens: Tokens,
    change: AccessListMembers.(String, Collection<Party>) -> Boolean,
) {
    val owner = call.listWriter(tokens) ?: return
    val urns = call.receivePartyUrns() ?: return
    if (urns.size > MAX_MEMBERS) {
        return call.altinnValidationProblem("RR.VLD-00001", "Cannot add or remove more than $MAX_MEMBERS members at a time.", "/data")
    }
    val id = call.pathParameters["identifier"]!!
    if (lists.get(id) == null) return call.notFound()
    val parties = urns.map { lists.members.party(it) ?: return call.partyNotFound() }
    if (lists.members.change(id, parties)) lists.changed(id)
    call.respondMembers(lists.members, owner, id, from = null)
}

private const val MAX_MEMBERS = 100

private suspend fun ApplicationCall.respondMembers(members: AccessListMembers, owner: String, id: String, from: String?) {
    val (page, next) = members.page(id, from)
    val body = buildJsonObject {
        putJsonObject("links") { next?.let { put("next", nextPageUrl("$ACCESS_LIST_PATH/$owner/$id/members", it)) } }
        put("data", JsonArray(page))
    }
    respondJson(HttpStatusCode.OK, body)
}

/** The party URNs in the body `{"data": [...]}`, or null after answering 415 or 400 when Altinn could not read them. */
private suspend fun ApplicationCall.receivePartyUrns(): List<PartyUrn>? {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        unsupportedMediaType()
        return null
    }
    val data = runCatching { Json.parseToJsonElement(receiveText()) }.getOrNull()
        ?.let { (it as? JsonObject)?.get("data") as? JsonArray }
    val urns = data?.map { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(PartyUrn::parse) }
    if (urns == null || urns.any { it == null }) {
        validationProblem(mapOf("data" to listOf("The JSON value could not be converted to a party URN.")))
        return null
    }
    return urns.filterNotNull()
}

/**
 * The name and description in the body `{"name": ..., "description": ...}`, or null after answering 415 or 400 when
 * Altinn could not read them. Altinn reads the field names whatever their case, and a missing description as empty.
 */
private suspend fun ApplicationCall.receiveListContent(): Pair<String, String>? {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        unsupportedMediaType()
        return null
    }
    val body = runCatching { Json.parseToJsonElement(receiveText()) }.getOrNull() as? JsonObject
    fun field(name: String) = body?.entries?.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeUnless { it is JsonNull }
    val name = field("name")
    val description = field("description")
    if (body == null || listOfNotNull(name, description).any { (it as? JsonPrimitive)?.isString != true }) {
        validationProblem(mapOf("$" to listOf("The JSON value could not be converted to CreateAccessListModel.")))
        return null
    }
    if (name == null) {
        validationProblem(mapOf("Name" to listOf("The Name field is required.")))
        return null
    }
    return name.jsonPrimitive.content to (description?.jsonPrimitive?.content ?: "")
}

private suspend fun ApplicationCall.partyNotFound() =
    altinnProblem(HttpStatusCode.BadRequest, "RR-00001", "One or more party references not found.")

private fun orgCode(resource: JsonObject): String? =
    ((resource["hasCompetentAuthority"] as? JsonObject)?.get("orgcode") as? JsonPrimitive)?.content

/** The actions in the body `{"actionFilters": [...]}`, none when it is left out or null, or null after answering 400. */
private suspend fun ApplicationCall.receiveActionFilters(): Set<String>? {
    val text = receiveText()
    if (text.isBlank()) {
        validationProblem(mapOf("" to listOf("A non-empty request body is required.")))
        return null
    }
    val body = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
    if (body == null) {
        validationProblem(mapOf("$" to listOf("The JSON value could not be converted to UpsertAccessListResourceConnectionDto.")))
        return null
    }
    val filters = body["actionFilters"]
    if (filters == null || filters is JsonNull) return emptySet()
    val actions = (filters as? JsonArray)?.map { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.content }
    if (actions == null || actions.any { it == null }) {
        validationProblem(mapOf("$.actionFilters" to listOf("The JSON value could not be converted to IReadOnlyList<string>.")))
        return null
    }
    return actions.filterNotNull().toSet()
}

private suspend fun ApplicationCall.altinnProblem(status: HttpStatusCode, code: String, title: String) = respondJson(
    status,
    buildJsonObject {
        put("type", "urn:altinn:error:$code")
        put("title", title)
        put("status", status.value)
        put("code", code)
        put("traceId", traceId())
    },
)

private suspend fun ApplicationCall.altinnValidationProblem(code: String, title: String, vararg paths: String) = respondJson(
    HttpStatusCode.BadRequest,
    buildJsonObject {
        put("type", "urn:altinn:error:STD-00000")
        put("title", "One or more validation errors occurred.")
        put("status", 400)
        put("code", "STD-00000")
        put(
            "validationErrors",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("code", code)
                        put("title", title)
                        put("paths", buildJsonArray { paths.forEach { add(JsonPrimitive(it)) } })
                    },
                )
            },
        )
        put("traceId", traceId())
    },
)

private const val OWNER_ORG_CODE = "acme"

/** The owner in the path in lower case, like Altinn turns an org code into its own, or null after answering 401 or 403. */
private suspend fun ApplicationCall.reader(tokens: Tokens): String? {
    val claims = bearerClaims(tokens)
    if (claims == null) {
        respond(HttpStatusCode.Unauthorized)
        return null
    }
    val scopes = claims.scopes()
    val owner = parameters["owner"]!!.lowercase()
    if (scopes.none { it in READ_SCOPES } || (owner != OWNER_ORG_CODE && scopes.none { it in OWNER_EXEMPT_SCOPES })) {
        respond(HttpStatusCode.Forbidden)
        return null
    }
    return owner
}

private val WRITE_SCOPES = setOf("altinn:resourceregistry/resource.admin", "altinn:resourceregistry/accesslist.write")

/** Like [reader], but the token needs one of [WRITE_SCOPES], and only the owner's own lists can be changed. */
private suspend fun ApplicationCall.listWriter(tokens: Tokens): String? {
    val claims = bearerClaims(tokens)
    if (claims == null) {
        respond(HttpStatusCode.Unauthorized)
        return null
    }
    val owner = parameters["owner"]!!.lowercase()
    if (claims.scopes().none { it in WRITE_SCOPES } || owner != OWNER_ORG_CODE) {
        respond(HttpStatusCode.Forbidden)
        return null
    }
    return owner
}

// Altinn's page token is the identifier or party uuid the next page starts at, as a JSON string in unpadded base64url.
// The mock uses it for connections too, with the resource the next page starts at
// Altinn's ETag for a list is weak, and its tag is the version as {"version":"7"} in base64url
private fun etag(version: Long) =
    "W/\"${Base64.getUrlEncoder().withoutPadding().encodeToString("""{"version":"$version"}""".toByteArray())}\""

// The version in a weak ETag this mock gave, or null for any other value
private fun versionIn(etag: String): Long? {
    if (!etag.startsWith("W/\"") || !etag.endsWith('"') || etag.length < 4) return null
    return try {
        val json = Json.parseToJsonElement(Base64.getUrlDecoder().decode(etag.drop(3).dropLast(1)).decodeToString()) as? JsonObject
        json?.get("version")?.jsonPrimitive?.content?.toLongOrNull()
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SerializationException) {
        null
    }
}

/** The versions an If-Match or If-None-Match header names: [any] for *, or the versions in its ETags. */
private class Versions(val any: Boolean, val versions: Set<Long>) {
    operator fun contains(version: Long?) = version != null && (any || version in versions)
}

/** The versions in the header [name], null when it is missing, or null after answering 400 the way Altinn does. */
private suspend fun ApplicationCall.versions(name: String): Result<Versions?> {
    val etags = request.headers.getAll(name)?.flatMap { it.split(',') }?.map { it.trim() }?.filter { it.isNotEmpty() }
    if (etags.isNullOrEmpty()) return Result.success(null)
    if (etags == listOf("*")) return Result.success(Versions(any = true, emptySet()))
    val versions = etags.map { versionIn(it) }
    if (versions.any { it == null }) {
        validationProblem(mapOf("conditions" to listOf("Invalid $name header. Invalid etag.")))
        return Result.failure(IllegalArgumentException(name))
    }
    return Result.success(Versions(any = false, versions.filterNotNull().toSet()))
}

/**
 * Whether If-Match and If-None-Match allow a write to a list of a version, which is null for a missing list, or null
 * after answering 400. Like Altinn's RequestConditionCollection binder, it takes * or weak ETags it gave, and nothing else.
 */
private suspend fun ApplicationCall.listCondition(): ((Long?) -> Boolean)? {
    val ifMatch = versions(HttpHeaders.IfMatch).getOrElse { return null }
    val ifNoneMatch = versions(HttpHeaders.IfNoneMatch).getOrElse { return null }
    return { version -> (ifMatch == null || version in ifMatch) && (ifNoneMatch == null || version !in ifNoneMatch) }
}

private fun encodeToken(identifier: String) =
    Base64.getUrlEncoder().withoutPadding().encodeToString(JsonPrimitive(identifier).toString().toByteArray())

private fun decodeToken(token: String): String? = try {
    (Json.parseToJsonElement(Base64.getUrlDecoder().decode(token).decodeToString()) as? JsonPrimitive)?.takeIf { it.isString }?.content
} catch (_: IllegalArgumentException) {
    null
} catch (_: SerializationException) {
    null
}

// Altinn writes the link to the next page as an absolute URL
private fun ApplicationCall.nextPageUrl(path: String, from: String): String {
    val origin = request.origin
    return "${origin.scheme}://${origin.serverHost}:${origin.serverPort}$path?token=${encodeToken(from)}"
}
