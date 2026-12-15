package dev.gpuctl.app.vultr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import kotlin.random.Random

/**
 * Minimal client for the Vultr API v2 (https://api.vultr.com/v2).
 *
 * - Sends `Authorization: Bearer <key>`; the key is read from [apiKey] for each request and
 *   never logged or included in errors.
 * - Retries HTTP 429 with exponential backoff (honouring `Retry-After` when present).
 *   GET requests are also retried on network errors and 5xx; mutating requests are not,
 *   because Vultr may already have acted on them.
 * - When [isDryRun] returns true, every non-GET request is written to [dryRunLog] and
 *   [VultrException.BlockedByDryRun] is thrown instead of sending it. GET requests are
 *   still sent so the app can show real state.
 *
 * This class has no Android dependencies so it can be unit-tested on the JVM.
 */
class VultrClient(
    private val http: OkHttpClient,
    private val apiKey: () -> String?,
    private val isDryRun: () -> Boolean,
    private val dryRunLog: DryRunLog,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl(),
    private val maxAttempts: Int = 5,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Instant = Instant::now,
    private val random: Random = Random.Default,
    allowCleartextForTests: Boolean = false,
) {
    init {
        require(baseUrl.isHttps || allowCleartextForTests) { "Vultr base URL must use HTTPS" }
        require(maxAttempts >= 1)
    }

    // ---- Read-only endpoints ----

    /** GET /regions (all pages). */
    suspend fun listRegions(): List<Region> =
        paginate("regions", RegionList.serializer()) { it.regions to it.meta }

    /** GET /snapshots (all pages). */
    suspend fun listSnapshots(): List<Snapshot> =
        paginate("snapshots", SnapshotList.serializer()) { it.snapshots to it.meta }

    // ---- Plumbing ----

    private suspend fun <P, T> paginate(
        path: String,
        serializer: DeserializationStrategy<P>,
        extract: (P) -> Pair<List<T>, Meta>,
    ): List<T> {
        val all = mutableListOf<T>()
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        repeat(MAX_PAGES) {
            val query = buildMap {
                put("per_page", PAGE_SIZE.toString())
                cursor?.let { put("cursor", it) }
            }
            val page = decode(serializer, request("GET", path, query = query))
            val (items, meta) = extract(page)
            all += items
            val next = meta.links.next
            if (next.isBlank() || !seen.add(next)) return all
            cursor = next
        }
        return all
    }

    private fun <T> decode(serializer: DeserializationStrategy<T>, body: String): T =
        try {
            json.decodeFromString(serializer, body)
        } catch (e: SerializationException) {
            throw VultrException.BadResponse("could not parse JSON", e)
        } catch (e: IllegalArgumentException) {
            throw VultrException.BadResponse("could not parse JSON", e)
        }

    /**
     * Sends one request and returns the response body (empty string for 204).
     * [path] is relative to the base URL, e.g. "snapshots".
     */
    internal suspend fun request(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
    ): String {
        val url = baseUrl.newBuilder().apply {
            addPathSegments(path)
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

        if (method != "GET" && isDryRun()) {
            dryRunLog.record(DryRunEntry(clock(), method, url.toString(), jsonBody))
            throw VultrException.BlockedByDryRun(method, "/" + path)
        }

        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) throw VultrException.NoApiKey()

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .method(method, jsonBody?.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val idempotent = method == "GET"
        var attempt = 0
        while (true) {
            attempt++
            val outcome = try {
                runInterruptible(Dispatchers.IO) {
                    http.newCall(request).execute().use { resp ->
                        Outcome(resp.code, resp.body.string(), resp.header("Retry-After"))
                    }
                }
            } catch (e: IOException) {
                if (idempotent && attempt < minOf(maxAttempts, NETWORK_ATTEMPTS)) {
                    sleep(backoffMillis(attempt))
                    continue
                }
                throw VultrException.Network(e)
            }

            when {
                outcome.code in 200..299 -> return outcome.body
                outcome.code == 429 -> {
                    if (attempt >= maxAttempts) throw VultrException.RateLimited(attempt)
                    sleep(retryAfterMillis(outcome.retryAfter) ?: backoffMillis(attempt))
                }
                outcome.code >= 500 && idempotent && attempt < minOf(maxAttempts, NETWORK_ATTEMPTS) ->
                    sleep(backoffMillis(attempt))
                outcome.code == 401 -> throw VultrException.Unauthorized(errorDetail(outcome.body))
                outcome.code == 403 -> throw VultrException.Forbidden(errorDetail(outcome.body))
                else -> throw VultrException.Http(outcome.code, errorDetail(outcome.body))
            }
        }
    }

    private class Outcome(val code: Int, val body: String, val retryAfter: String?)

    /** 1s, 2s, 4s, 8s, 16s (capped) plus up to 250 ms of jitter. */
    internal fun backoffMillis(attempt: Int): Long {
        val base = BASE_BACKOFF_MS shl (attempt - 1).coerceIn(0, 4)
        return base.coerceAtMost(MAX_BACKOFF_MS) + random.nextLong(0, 250)
    }

    private fun retryAfterMillis(header: String?): Long? =
        header?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.let { (it * 1000).coerceAtMost(MAX_RETRY_AFTER_MS) }

    private fun errorDetail(body: String): String {
        if (body.isBlank()) return ""
        val parsed = runCatching { json.decodeFromString(ErrorBody.serializer(), body).error }.getOrNull()
        val text = parsed?.takeIf { it.isNotBlank() } ?: body
        return text.replace(Regex("\\s+"), " ").trim().take(300)
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.vultr.com/v2/"
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 100
        private const val NETWORK_ATTEMPTS = 3
        private const val BASE_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 16_000L
        private const val MAX_RETRY_AFTER_MS = 60_000L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        internal val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }
    }
}
