package no.kartverket.altinnmanagement.mock

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AccessListWritesTest {

    private val path = "/resourceregistry/api/v1/access-lists/acme"

    private val write = "altinn:resourceregistry/accesslist.write"

    private suspend fun ApplicationTestBuilder.put(
        id: String,
        body: String = """{"name":"Navn","description":"Beskrivelse"}""",
        condition: String? = null,
        scope: String = write,
        url: String = "$path/$id",
        etag: String = "*",
    ) = client.put(url) {
        header(HttpHeaders.Authorization, "Bearer ${altinnToken(scope)}")
        condition?.let { header(it, etag) }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun ApplicationTestBuilder.delete(id: String, scope: String = write) =
        client.delete("$path/$id") { header(HttpHeaders.Authorization, "Bearer ${altinnToken(scope)}") }

    private suspend fun ApplicationTestBuilder.read(url: String) =
        client.get(url) { header(HttpHeaders.Authorization, "Bearer ${altinnToken("altinn:resourceregistry/accesslist.read")}") }

    private fun JsonObject.text(field: String) = getValue(field).jsonPrimitive.content

    private suspend fun ApplicationTestBuilder.etag(id: String) = read("$path/$id").headers[HttpHeaders.ETag]!!

    private suspend fun ApplicationTestBuilder.addMember(id: String) = client.post("$path/$id/members") {
        header(HttpHeaders.Authorization, "Bearer ${altinnToken(write)}")
        contentType(ContentType.Application.Json)
        setBody("""{"data":["urn:altinn:organization:identifier-no:999999999"]}""")
    }

    @Test
    fun `creates a list with If-None-Match, and answers 200 with it as Altinn keeps it`() = mockApi {
        val response = put("acme-ny", condition = HttpHeaders.IfNoneMatch)

        assertEquals(HttpStatusCode.OK, response.status)
        val list = response.json().jsonObject
        assertEquals("urn:altinn:access-list:acme:acme-ny", list.text("urn"))
        assertEquals("acme-ny", list.text("identifier"))
        assertEquals("Navn", list.text("name"))
        assertEquals("Beskrivelse", list.text("description"))
        assertTrue(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{6}\+00:00""").matches(list.text("createdAt")))
        assertEquals(list.text("createdAt"), list.text("updatedAt"))
        assertEquals(list, read("$path/acme-ny").json().jsonObject)
    }

    @Test
    fun `answers 412 to If-None-Match when the list is there, and leaves it as it was`() = mockApi {
        val before = read("$path/internt").json()

        assertEquals(HttpStatusCode.PreconditionFailed, put("internt", condition = HttpHeaders.IfNoneMatch).status)
        assertEquals(before, read("$path/internt").json())
    }

    @Test
    fun `changes the name and description with If-Match, keeping when the list was created`() = mockApi {
        val before = read("$path/internt").json().jsonObject

        val response = put("internt", """{"Name":"Nytt navn"}""", condition = HttpHeaders.IfMatch)

        assertEquals(HttpStatusCode.OK, response.status)
        val list = response.json().jsonObject
        assertEquals("Nytt navn", list.text("name"))
        assertEquals("", list.text("description"))
        assertEquals(before.text("createdAt"), list.text("createdAt"))
        assertNotEquals(before.text("updatedAt"), list.text("updatedAt"))
    }

    @Test
    fun `gives a list a weak ETag, and changes it with If-Match on that ETag, answering with the new one`() = mockApi {
        val etag = etag("internt")
        assertTrue(Regex("""W/"[A-Za-z0-9_-]+"""").matches(etag), etag)

        val response = put("internt", """{"name":"Nytt navn"}""", condition = HttpHeaders.IfMatch, etag = etag)

        assertEquals(HttpStatusCode.OK, response.status)
        val changed = response.headers[HttpHeaders.ETag]!!
        assertNotEquals(etag, changed)
        assertEquals(changed, etag("internt"))
    }

    @Test
    fun `answers 412 to If-Match on an ETag from before a change, and leaves the list as it was`() = mockApi {
        val old = etag("internt")
        put("internt", """{"name":"Først"}""")
        val before = read("$path/internt").json()

        assertEquals(HttpStatusCode.PreconditionFailed, put("internt", """{"name":"Sist"}""", condition = HttpHeaders.IfMatch, etag = old).status)
        assertEquals(before, read("$path/internt").json())
    }

    @Test
    fun `answers 400 to If-Match with an ETag it did not give, as Altinn does, and changes nothing`() = mockApi {
        val etag = etag("internt")
        for (invalid in listOf(etag.removePrefix("W/"), "W/\"stale\"")) {
            val response = put("internt", condition = HttpHeaders.IfMatch, etag = invalid)

            assertEquals(HttpStatusCode.BadRequest, response.status, invalid)
            assertTrue("Invalid If-Match header" in response.json().jsonObject.getValue("errors").toString(), invalid)
        }
        assertEquals(etag, etag("internt"))
    }

    @Test
    fun `keeps the version when a put changes nothing, and gives a new one for a change to members or connections`() = mockApi {
        val name = read("$path/internt").json().jsonObject.text("name")
        val start = etag("internt")
        val same = put("internt", """{"name":"$name","description":"${read("$path/internt").json().jsonObject.text("description")}"}""")
        assertEquals(start, same.headers[HttpHeaders.ETag])

        addMember("internt")
        val afterMember = etag("internt")
        assertNotEquals(start, afterMember)
        addMember("internt")
        assertEquals(afterMember, etag("internt"))

        put("acme-geonorge", body = """{"actionFilters":["read"]}""", url = "$path/internt/resource-connections/acme-geonorge")
        assertNotEquals(afterMember, etag("internt"))
    }

    @Test
    fun `answers 412 to If-Match when the list is missing, and creates nothing`() = mockApi {
        assertEquals(HttpStatusCode.PreconditionFailed, put("acme-ny", condition = HttpHeaders.IfMatch).status)
        assertEquals(HttpStatusCode.NotFound, read("$path/acme-ny").status)
    }

    @Test
    fun `creates or changes a list without a condition`() = mockApi {
        assertEquals(HttpStatusCode.OK, put("acme-ny").status)
        assertEquals(HttpStatusCode.OK, put("acme-ny", """{"name":"Igjen"}""").status)
        assertEquals("Igjen", read("$path/acme-ny").json().jsonObject.text("name"))
    }

    @Test
    fun `answers 400 without a name or to a field that is not a string, and 415 to a body that is not JSON`() = mockApi {
        assertEquals(HttpStatusCode.BadRequest, put("acme-ny", """{"description":"Bare beskrivelse"}""").status)
        assertEquals(HttpStatusCode.BadRequest, put("acme-ny", """{"name":1}""").status)
        assertEquals(HttpStatusCode.BadRequest, put("acme-ny", "ikke json").status)
        val text = client.put("$path/acme-ny") {
            header(HttpHeaders.Authorization, "Bearer ${altinnToken(write)}")
            contentType(ContentType.Text.Plain)
            setBody("""{"name":"Navn"}""")
        }
        assertEquals(HttpStatusCode.UnsupportedMediaType, text.status)
        assertEquals(HttpStatusCode.NotFound, read("$path/acme-ny").status)
    }

    @Test
    fun `deletes a list, its members and its connections, and answers 200 with the list as it was`() = mockApi {
        addMember("internt")
        put("acme-geonorge", body = """{"actionFilters":["read"]}""", url = "$path/internt/resource-connections/acme-geonorge")
        val before = read("$path/internt").json()

        val response = delete("internt")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(before, response.json())
        assertEquals(HttpStatusCode.NotFound, read("$path/internt").status)
        put("internt", condition = HttpHeaders.IfNoneMatch)
        assertTrue(read("$path/internt/members").json().jsonObject.getValue("data").jsonArray.isEmpty())
        assertTrue(read("$path/internt/resource-connections").json().jsonObject.getValue("data").jsonArray.isEmpty())
    }

    @Test
    fun `answers 204 to deleting a list it does not have`() = mockApi {
        assertEquals(HttpStatusCode.NoContent, delete("acme-finnes-ikke").status)
    }

    @Test
    fun `answers 401 without a token, and 403 without a write scope or for another owner`() = mockApi {
        assertEquals(HttpStatusCode.Unauthorized, client.delete("$path/internt").status)
        assertEquals(HttpStatusCode.Forbidden, put("internt", scope = "altinn:resourceregistry/accesslist.read").status)
        assertEquals(HttpStatusCode.Forbidden, delete("internt", scope = "altinn:resourceregistry/accesslist.read").status)
        assertEquals(HttpStatusCode.Forbidden, put("liste", url = "/resourceregistry/api/v1/access-lists/skd/liste").status)
        assertEquals(HttpStatusCode.OK, read("$path/internt").status)
    }
}
