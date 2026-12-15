package dev.gpuctl.app.vultr

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant
import kotlin.random.Random

class VultrClientTest {
    private lateinit var server: MockWebServer
    private val sleeps = mutableListOf<Long>()
    private val log = DryRunLog()
    private var dryRun = false
    private var key: String? = API_KEY

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun client(maxAttempts: Int = 5) = VultrClient(
        http = OkHttpClient(),
        apiKey = { key },
        isDryRun = { dryRun },
        dryRunLog = log,
        baseUrl = server.url("/v2/"),
        maxAttempts = maxAttempts,
        sleep = { sleeps += it },
        clock = { Instant.parse("2026-01-01T00:00:00Z") },
        random = Random(0),
        allowCleartextForTests = true,
    )

    private fun json(code: Int, body: String, vararg headers: Pair<String, String>) =
        MockResponse.Builder().code(code).body(body).apply {
            addHeader("Content-Type", "application/json")
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()

    // ---- Requests and parsing ----

    @Test
    fun listSnapshots_sendsBearerAuthAndParsesFields() = runTest {
        server.enqueue(json(200, SNAPSHOT_PAGE_1.replace(NEXT_CURSOR, "")))

        val snapshots = client().listSnapshots()

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/v2/snapshots", req.url.encodedPath)
        assertEquals("100", req.url.queryParameter("per_page"))
        assertEquals("Bearer $API_KEY", req.headers["Authorization"])
        assertEquals("application/json", req.headers["Accept"])

        assertEquals(1, snapshots.size)
        val s = snapshots.single()
        assertEquals("5359435d-28b6-4a7a-a4f7-3c2c3f8d1a5f", s.id)
        assertEquals("2026-12-01T20:15:33+00:00", s.dateCreated)
        assertEquals("stream-server", s.description)
        assertEquals(375_809_638_400L, s.size)
        assertEquals(120_000_000_000L, s.compressedSize)
        assertEquals(SnapshotStatus.COMPLETE, s.status)
    }

    @Test
    fun listSnapshots_followsCursorUntilNextIsEmpty() = runTest {
        server.enqueue(json(200, SNAPSHOT_PAGE_1))
        server.enqueue(json(200, SNAPSHOT_PAGE_2))

        val snapshots = client().listSnapshots()

        assertEquals(listOf("5359435d-28b6-4a7a-a4f7-3c2c3f8d1a5f", "aaaa0000-0000-4000-8000-000000000002"), snapshots.map { it.id })
        assertNull(server.takeRequest().url.queryParameter("cursor"))
        assertEquals(NEXT_CURSOR, server.takeRequest().url.queryParameter("cursor"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun listRegions_parses() = runTest {
        server.enqueue(json(200, """{"regions":[{"id":"ewr","city":"New Jersey","country":"US","continent":"North America","options":["ddos_protection"]}],"meta":{"total":1,"links":{"next":"","prev":""}}}"""))

        val regions = client().listRegions()

        assertEquals("/v2/regions", server.takeRequest().url.encodedPath)
        assertEquals("ewr", regions.single().id)
        assertEquals("New Jersey", regions.single().city)
    }

    @Test
    fun unknownFieldsAreIgnored() = runTest {
        server.enqueue(json(200, """{"snapshots":[{"id":"x","status":"pending","brand_new_field":{"a":1}}],"meta":{"total":1,"links":{"next":"","prev":""}},"extra":true}"""))
        assertEquals(SnapshotStatus.PENDING, client().listSnapshots().single().status)
    }

    // ---- Errors ----

    @Test
    fun http401_mapsToUnauthorized_withServerMessage_andNoKey() = runTest {
        server.enqueue(json(401, """{"error":"Invalid API token.","status":401}"""))

        val e = expect<VultrException.Unauthorized> { client().listSnapshots() }

        assertTrue(e.message!!.contains("401"))
        assertTrue(e.message!!.contains("Invalid API token."))
        assertFalse(e.message!!.contains(API_KEY))
        assertEquals("401 must not be retried", 1, server.requestCount)
    }

    @Test
    fun http403_mapsToForbidden() = runTest {
        server.enqueue(json(403, """{"error":"Unauthorized IP address","status":403}"""))
        val e = expect<VultrException.Forbidden> { client().listRegions() }
        assertTrue(e.message!!.contains("Unauthorized IP address"))
    }

    @Test
    fun otherHttpError_usesRawBodyWhenNotJson() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("not here").build())
        val e = expect<VultrException.Http> { client().listRegions() }
        assertEquals(404, e.code)
        assertTrue(e.message!!.contains("not here"))
    }

    @Test
    fun malformedJson_mapsToBadResponse() = runTest {
        server.enqueue(json(200, "{not json"))
        expect<VultrException.BadResponse> { client().listSnapshots() }
    }

    @Test
    fun networkFailure_mapsToNetwork_afterRetryingGet() = runTest {
        val c = client()
        server.close() // nothing listening any more

        expect<VultrException.Network> { c.listRegions() }
        assertEquals("GET retried twice before giving up", 2, sleeps.size)
    }

    @Test
    fun missingKey_failsWithoutSending() = runTest {
        key = "  "
        expect<VultrException.NoApiKey> { client().listRegions() }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun keyIsTrimmed() = runTest {
        key = "  $API_KEY\n"
        server.enqueue(json(200, EMPTY_REGIONS))
        client().listRegions()
        assertEquals("Bearer $API_KEY", server.takeRequest().headers["Authorization"])
    }

    // ---- 429 backoff ----

    @Test
    fun http429_retriesHonouringRetryAfter() = runTest {
        server.enqueue(json(429, """{"error":"Rate limit exceeded","status":429}""", "Retry-After" to "2"))
        server.enqueue(json(200, EMPTY_REGIONS))

        client().listRegions()

        assertEquals(2, server.requestCount)
        assertEquals(listOf(2_000L), sleeps)
    }

    @Test
    fun http429_withoutRetryAfter_usesExponentialBackoff() = runTest {
        repeat(3) { server.enqueue(json(429, "")) }
        server.enqueue(json(200, EMPTY_REGIONS))

        client().listRegions()

        assertEquals(4, server.requestCount)
        assertEquals(3, sleeps.size)
        // 1s, 2s, 4s, each plus < 250 ms jitter
        listOf(1_000L, 2_000L, 4_000L).zip(sleeps).forEach { (base, actual) ->
            assertTrue("$actual should be in [$base, ${base + 250})", actual >= base && actual < base + 250)
        }
    }

    @Test
    fun http429_givesUpAfterMaxAttempts() = runTest {
        repeat(3) { server.enqueue(json(429, "")) }

        expect<VultrException.RateLimited> { client(maxAttempts = 3).listRegions() }

        assertEquals(3, server.requestCount)
        assertEquals(2, sleeps.size)
    }

    @Test
    fun http429_isRetriedForMutationsToo() = runTest {
        server.enqueue(json(429, "", "Retry-After" to "1"))
        server.enqueue(json(202, "{}"))

        client().request("POST", "snapshots", jsonBody = "{}")

        assertEquals(2, server.requestCount)
    }

    @Test
    fun http500_isRetriedForGet() = runTest {
        server.enqueue(json(500, ""))
        server.enqueue(json(200, EMPTY_REGIONS))
        client().listRegions()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun http500_isNotRetriedForMutations() = runTest {
        server.enqueue(json(500, """{"error":"boom","status":500}"""))
        server.enqueue(json(202, "{}"))

        val e = expect<VultrException.Http> { client().request("POST", "instances", jsonBody = "{}") }

        assertEquals(500, e.code)
        assertEquals(1, server.requestCount)
    }

    // ---- Dry run ----

    @Test
    fun dryRun_logsMutationsInsteadOfSending() = runTest {
        dryRun = true
        val body = """{"instance_id":"abc","description":"test"}"""

        val e = expect<VultrException.BlockedByDryRun> { client().request("POST", "snapshots", jsonBody = body) }

        assertEquals(0, server.requestCount)
        assertTrue(e.message!!.contains("POST /snapshots"))
        val entry = log.entries.value.single()
        assertEquals("POST", entry.method)
        assertEquals(server.url("/v2/snapshots").toString(), entry.url)
        assertEquals(body, entry.body)
        assertFalse(entry.toString().contains(API_KEY))
    }

    @Test
    fun dryRun_blocksDeleteEvenWithoutKey() = runTest {
        dryRun = true
        key = null
        expect<VultrException.BlockedByDryRun> { client().request("DELETE", "instances/abc") }
        assertEquals(0, server.requestCount)
        assertEquals("DELETE", log.entries.value.single().method)
    }

    @Test
    fun dryRun_stillSendsReads() = runTest {
        dryRun = true
        server.enqueue(json(200, EMPTY_REGIONS))
        client().listRegions()
        assertEquals(1, server.requestCount)
        assertTrue(log.entries.value.isEmpty())
    }

    @Test
    fun dryRunLog_keepsNewestEntriesUpToCapacity() {
        val small = DryRunLog(capacity = 2)
        repeat(3) { small.record(DryRunEntry(Instant.EPOCH, "POST", "u$it", null)) }
        assertEquals(listOf("u1", "u2"), small.entries.value.map { it.url })
    }

    // ---- Transport ----

    @Test
    fun rejectsNonHttpsBaseUrl() {
        try {
            VultrClient(OkHttpClient(), { API_KEY }, { false }, log, baseUrl = "http://api.vultr.com/v2/".toHttpUrl())
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
        }
    }

    private suspend inline fun <reified T : Throwable> expect(block: suspend () -> Unit): T {
        try {
            block()
        } catch (t: Throwable) {
            if (t is T) return t
            throw AssertionError("Expected ${T::class.simpleName} but got $t", t)
        }
        throw AssertionError("Expected ${T::class.simpleName} but nothing was thrown")
    }

    private companion object {
        const val API_KEY = "TESTKEY0123456789ABCDEFGHIJKLMNOPQRS"
        const val NEXT_CURSOR = "bmV4dF9fYWFhYQ=="
        const val EMPTY_REGIONS = """{"regions":[],"meta":{"total":0,"links":{"next":"","prev":""}}}"""
        const val SNAPSHOT_PAGE_1 = """
            {"snapshots":[{"id":"5359435d-28b6-4a7a-a4f7-3c2c3f8d1a5f","date_created":"2026-12-01T20:15:33+00:00",
              "description":"stream-server","size":375809638400,"compressed_size":120000000000,
              "status":"complete","os_id":215,"app_id":0}],
             "meta":{"total":2,"links":{"next":"$NEXT_CURSOR","prev":""}}}"""
        const val SNAPSHOT_PAGE_2 = """
            {"snapshots":[{"id":"aaaa0000-0000-4000-8000-000000000002","date_created":"2026-11-01T10:00:00+00:00",
              "description":"older","size":1000,"status":"complete"}],
             "meta":{"total":2,"links":{"next":"","prev":"x"}}}"""
    }
}
