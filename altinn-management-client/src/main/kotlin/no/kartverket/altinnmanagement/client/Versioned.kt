package no.kartverket.altinnmanagement.client

/**
 * [value] as Altinn has it now, and [etag], which names this version of it: a strong entity tag in quotes, like
 * `"eyJ2ZXJzaW9uIjoiNyJ9"`. It is another one each time the object changes, also in a way [value] does not show.
 */
public data class Versioned<out T>(
    public val value: T,
    public val etag: String,
)
