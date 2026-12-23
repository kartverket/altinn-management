package no.kartverket.altinnmanagement.restserver

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenApiSpecFileTest {

    @Test
    fun `the checked-in spec is the one the server serves`() = testServer {
        val served = client.get("/openapi").bodyAsText() + "\n"
        val file = File("openapi.json")
        if (System.getProperty("openApiSpec.write") == "true") file.writeText(served)

        assertEquals(file.readText(), served, "openapi.json is stale - run ./gradlew generateOpenApiSpec")
    }

    @Test
    fun `promises an ETag only on GET and PUT of the four objects that take If-Match`() = testServer {
        val paths = Json.parseToJsonElement(client.get("/openapi").bodyAsText()).jsonObject.getValue("paths").jsonObject
        val withETag = paths.flatMap { (path, operations) ->
            operations.jsonObject.mapNotNull { (method, operation) ->
                val responses = (operation as? JsonObject)?.get("responses")?.jsonObject ?: return@mapNotNull null
                val promises = responses.values.any { it.jsonObject["headers"]?.jsonObject?.containsKey("ETag") == true }
                if (promises) "${method.uppercase()} $path" else null
            }
        }.toSet()

        val objects = listOf(
            "/api/maskinportenschemas/{id}",
            "/api/genericaccessresources/{id}",
            "/api/genericaccessresources/{id}/policy",
            "/api/accesslists/{id}",
        )
        assertEquals(objects.flatMap { listOf("GET $it", "PUT $it") }.toSet(), withETag)
    }
}
