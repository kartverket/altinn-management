package no.kartverket.altinnmanagement.client.exception

/** The owner's access list has changed in Altinn since the ETag the change was sent with, so nothing was changed. */
public class AccessListChangedException internal constructor(
    public val accessListId: String,
    statusCode: Int,
    responseBody: String,
) : AltinnManagementException("Access list $accessListId has changed in Altinn Resource Registry since its ETag", statusCode, responseBody)
