package no.kartverket.altinnmanagement.client.http

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import no.kartverket.altinnmanagement.client.support.assertNoTokenIn
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JavaOutgoingHttpClientTest {

    private val noRedirects = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    private fun serving(handle: (HttpExchange) -> Unit, block: (URI) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            createContext("/", handle)
            start()
        }
        try {
            block(URI("http://localhost:${server.address.port}/resourceregistry/api/v1/resource"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `refuses an HttpClient that follows redirects`() {
        val following = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()

        val e = assertFailsWith<IllegalArgumentException> { JavaOutgoingHttpClient(following, Duration.ofSeconds(3)) }

        assertContains(e.message!!, "redirects")
    }

    @Test
    fun `rejects a request timeout that is not positive`() {
        val e = assertFailsWith<IllegalArgumentException> { JavaOutgoingHttpClient(noRedirects, Duration.ZERO) }

        assertContains(e.message!!, "positive")
    }

    @Test
    fun `sends the method, headers and body`() {
        val received = CompletableFuture<Triple<String, String?, ByteArray>>()
        val body = "grant_type=x&assertion=y".toByteArray()
        serving(
            { exchange ->
                received.complete(
                    Triple(exchange.requestMethod, exchange.requestHeaders.getFirst("Authorization"), exchange.requestBody.readBytes()),
                )
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
            },
        ) { url ->
            runBlocking {
                JavaOutgoingHttpClient(noRedirects, Duration.ofSeconds(3))
                    .send(OutgoingRequest(HttpMethod.POST, url, mapOf("Authorization" to "Bearer test-token"), body))
            }
        }

        val (method, authorization, receivedBody) = received.get()
        assertEquals("POST", method)
        assertEquals("Bearer test-token", authorization)
        assertContentEquals(body, receivedBody)
    }

    @Test
    fun `keeps a header value the JDK rejects out of the error`() {
        val url = URI("http://localhost/resourceregistry/api/v1/resource")
        val request = OutgoingRequest(HttpMethod.GET, url, mapOf("Authorization" to "Bearer secret-mp\ntoken"))

        val e = assertFailsWith<IllegalArgumentException> {
            runBlocking { JavaOutgoingHttpClient(noRedirects, Duration.ofSeconds(3)).send(request) }
        }

        assertContains(e.message!!, "Authorization")
        assertNoTokenIn(e, "secret-mp")
    }

    @Test
    fun `returns the status, content type and body bytes as the server sent them`() {
        val body = """{"error":"ikke funnet: æøå"}""".toByteArray(Charsets.ISO_8859_1)
        serving(
            { exchange ->
                exchange.responseHeaders.add("Content-Type", "application/json;charset=ISO-8859-1")
                exchange.sendResponseHeaders(404, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            },
        ) { url ->
            val response = runBlocking {
                JavaOutgoingHttpClient(noRedirects, Duration.ofSeconds(3)).send(OutgoingRequest(HttpMethod.GET, url, emptyMap()))
            }

            assertEquals(404, response.statusCode)
            assertEquals("application/json;charset=ISO-8859-1", response.contentType)
            assertContentEquals(body, response.body)
        }
    }

    @Test
    fun `gives the response headers whatever the case of their names`() {
        serving(
            { exchange ->
                exchange.responseHeaders.add("ETag", "W/\"eyJ2ZXJzaW9uIjoiNyJ9\"")
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
            },
        ) { url ->
            val response = runBlocking {
                JavaOutgoingHttpClient(noRedirects, Duration.ofSeconds(3)).send(OutgoingRequest(HttpMethod.GET, url, emptyMap()))
            }

            assertEquals("W/\"eyJ2ZXJzaW9uIjoiNyJ9\"", response.header("etag"))
            assertEquals("W/\"eyJ2ZXJzaW9uIjoiNyJ9\"", response.header("ETag"))
        }
    }

    @Test
    fun `gives up when the server does not answer within the request timeout`() {
        val answer = CountDownLatch(1)
        serving({ exchange -> answer.await().also { exchange.close() } }) { url ->
            try {
                assertFailsWith<HttpTimeoutException> {
                    runBlocking {
                        withTimeout(5_000) {
                            JavaOutgoingHttpClient(noRedirects, Duration.ofMillis(100)).send(OutgoingRequest(HttpMethod.GET, url, emptyMap()))
                        }
                    }
                }
            } finally {
                answer.countDown()
            }
        }
    }

    @Test
    fun `gives up when the server stalls in the middle of the body`() {
        val finish = CountDownLatch(1)
        serving(
            { exchange ->
                exchange.sendResponseHeaders(200, 100)
                exchange.responseBody.write("""{"access_token":""".toByteArray())
                exchange.responseBody.flush()
                finish.await()
                exchange.close()
            },
        ) { url ->
            try {
                assertFailsWith<HttpTimeoutException> {
                    runBlocking {
                        withTimeout(5_000) {
                            JavaOutgoingHttpClient(noRedirects, Duration.ofMillis(100)).send(OutgoingRequest(HttpMethod.GET, url, emptyMap()))
                        }
                    }
                }
            } finally {
                finish.countDown()
            }
        }
    }
}
