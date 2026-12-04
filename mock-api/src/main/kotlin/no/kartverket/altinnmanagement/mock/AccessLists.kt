package no.kartverket.altinnmanagement.mock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap

/** Kartverket's access lists in memory, each as Altinn returns it, in the order Altinn pages them: by identifier. */
class AccessLists(
    lists: List<JsonObject>,
    val members: AccessListMembers = AccessListMembers.seeded(),
    val connections: AccessListConnections = AccessListConnections(),
) {
    // The server answers requests in parallel, so every read and write of the lists holds the lock
    private val lists = TreeMap(lists.associateBy { it.getValue("identifier").jsonPrimitive.content })

    /** The list [id]. The id must match exactly, case included. */
    fun get(id: String): JsonObject? = synchronized(this) { lists[id] }

    /** Up to [PAGE_SIZE] lists from the identifier [from] on, [from] included, and the identifier the next page starts at. */
    fun page(from: String?): Pair<List<JsonObject>, String?> = synchronized(this) {
        val rest = (if (from == null) lists else lists.tailMap(from, true)).values.take(PAGE_SIZE + 1)
        val next = rest.getOrNull(PAGE_SIZE)?.getValue("identifier")?.jsonPrimitive?.content
        return rest.take(PAGE_SIZE) to next
    }

    /**
     * Creates the list [id] of [owner], or replaces its name and description, and returns it. Returns null and changes
     * nothing when the list is missing and [create] is false, or is there and [update] is false.
     */
    fun put(owner: String, id: String, name: String, description: String, create: Boolean, update: Boolean): JsonObject? {
        val now = altinnTimestamp()
        synchronized(this) {
            val old = lists[id]
            if (if (old == null) !create else !update) return null
            val list = buildJsonObject {
                put("urn", "urn:altinn:access-list:$owner:$id")
                put("identifier", id)
                put("name", name)
                put("description", description)
                put("createdAt", old?.getValue("createdAt")?.jsonPrimitive?.content ?: now)
                put("updatedAt", now)
            }
            lists[id] = list
            return list
        }
    }

    /** Deletes the list [id], its members and its connections, and returns the list as it was, or null when there was none. */
    fun delete(id: String): JsonObject? = synchronized(this) { lists.remove(id) }?.also {
        members.clear(id)
        connections.clear(id)
    }

    companion object {
        const val PAGE_SIZE = 20

        fun seeded(): AccessLists {
            val json = AccessLists::class.java.getResource("/access-lists.json")!!.readText()
            return AccessLists(Json.parseToJsonElement(json).jsonArray.map { it.jsonObject })
        }
    }
}

private val TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxxx")

/** The time now the way Altinn writes it, like `2026-09-22T12:18:21.977010+00:00`. */
internal fun altinnTimestamp(): String = OffsetDateTime.now(ZoneOffset.UTC).format(TIMESTAMP)
