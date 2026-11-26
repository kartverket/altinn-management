package no.kartverket.altinnmanagement.mock

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap

/** The resources each access list is connected to, by resource identifier, which is the order Altinn pages them in. */
class AccessListConnections {
    private class Connection(val actions: Set<String>, val createdAt: String, val updatedAt: String)

    private val connections = mutableMapOf<String, TreeMap<String, Connection>>()

    /** Up to [PAGE_SIZE] connections of the list [id] from the resource [from] on, [from] included, and the resource the next page starts at. */
    fun page(id: String, from: String?): Pair<List<JsonObject>, String?> = synchronized(this) {
        val all = connections[id] ?: TreeMap()
        val rest = (if (from == null) all else all.tailMap(from, true)).entries.take(PAGE_SIZE + 1)
        rest.take(PAGE_SIZE).map { (resource, connection) -> json(resource, connection, withActions = true) } to rest.getOrNull(PAGE_SIZE)?.key
    }

    /** The list's connection to [resource], or none, the way Altinn includes it in a list. */
    fun to(id: String, resource: String, withActions: Boolean): List<JsonObject> = synchronized(this) {
        listOfNotNull(connections[id]?.get(resource)?.let { json(resource, it, withActions) })
    }

    /**
     * Connects the list [id] to [resource] for [actions], or gives a connection that is there these actions in place of
     * its own. Like Altinn, a connection whose actions are the same is left as it was.
     */
    fun upsert(id: String, resource: String, actions: Set<String>): JsonObject = synchronized(this) {
        val list = connections.getOrPut(id) { TreeMap() }
        val now = now()
        val old = list[resource]
        val connection = when {
            old == null -> Connection(actions, now, now)
            old.actions == actions -> old
            else -> Connection(actions, old.createdAt, now)
        }
        list[resource] = connection
        json(resource, connection, withActions = true)
    }

    /** Removes the connection and gives it as it was, or null when the list has none to [resource]. */
    fun remove(id: String, resource: String): JsonObject? = synchronized(this) {
        connections[id]?.remove(resource)?.let { json(resource, it, withActions = true) }
    }

    // Altinn leaves out actionFilters when there are none, as for a connection for every action
    private fun json(resource: String, connection: Connection, withActions: Boolean) = buildJsonObject {
        put("resourceIdentifier", resource)
        if (withActions && connection.actions.isNotEmpty()) {
            put("actionFilters", JsonArray(connection.actions.sorted().map(::JsonPrimitive)))
        }
        put("createdAt", connection.createdAt)
        put("updatedAt", connection.updatedAt)
    }

    companion object {
        const val PAGE_SIZE = 100

        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxxx")

        private fun now() = OffsetDateTime.now(ZoneOffset.UTC).format(TIME)
    }
}
