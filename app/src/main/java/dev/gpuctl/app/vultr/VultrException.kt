package dev.gpuctl.app.vultr

/**
 * Errors from [VultrClient]. Messages are written for the user and never contain the API key.
 */
sealed class VultrException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** No API key has been saved in settings. */
    class NoApiKey : VultrException("No API key saved. Add your Vultr API key in Settings.")

    /** HTTP 401: the key is wrong, revoked, or not allowed from this IP. */
    class Unauthorized(detail: String) : VultrException(
        "Vultr rejected the API key (401). Check the key in Settings and that API access " +
            "control allows this phone's IP address." + detailSuffix(detail),
    )

    /** HTTP 403: authenticated but not permitted. */
    class Forbidden(detail: String) : VultrException("Vultr refused the request (403)." + detailSuffix(detail))

    /** HTTP 429 that persisted after retrying with backoff. */
    class RateLimited(attempts: Int) : VultrException(
        "Vultr is rate-limiting requests (429). Gave up after $attempts attempts; try again in a minute.",
    )

    /** Any other non-success HTTP status. */
    class Http(val code: Int, detail: String) : VultrException("Vultr returned HTTP $code." + detailSuffix(detail))

    /** Could not reach Vultr: no connection, DNS failure, timeout, TLS failure. */
    class Network(cause: Throwable) : VultrException(
        "Could not reach Vultr. Check your connection and try again. (${cause.javaClass.simpleName})",
        cause,
    )

    /** The response could not be understood. */
    class BadResponse(detail: String, cause: Throwable? = null) :
        VultrException("Unexpected response from Vultr: $detail", cause)

    /** A mutating request was stopped because dry-run mode is on. */
    class BlockedByDryRun(method: String, path: String) :
        VultrException("Dry-run is on: $method $path was logged, not sent.")

    private companion object {
        fun detailSuffix(detail: String) = if (detail.isBlank()) "" else " $detail"
    }
}
