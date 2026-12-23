package no.kartverket.altinnmanagement.client.http

import java.net.URI

public fun interface OutgoingHttpClient {
    public suspend fun send(request: OutgoingRequest): OutgoingResponse
}

public class OutgoingRequest(
    public val method: HttpMethod,
    public val url: URI,
    public val headers: Map<String, String>,
    public val body: ByteArray? = null,
)

public class OutgoingResponse(
    public val statusCode: Int,
    public val contentType: String?,
    public val body: ByteArray,
    public val headers: Map<String, String> = emptyMap(),
) {
    /** The value of the response header [name], whatever its case, or null when there is none. */
    public fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}
