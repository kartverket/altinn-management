package no.kartverket.altinnmanagement.client.exception

/**
 * The policy in Altinn has parts that [no.kartverket.altinnmanagement.client.GenericAccessResourcePolicy] cannot hold.
 * It is not shown without them, since it could then be sent back and replace the one in Altinn. [etag] names this
 * version of the policy, so that it can still be replaced on purpose.
 */
public class UnsupportedPolicyException internal constructor(
    reason: String,
    public val etag: String,
    cause: Throwable? = null,
) : AltinnManagementException("The policy in Altinn has parts this client cannot hold: $reason", cause = cause)
