package dev.gpuctl.app.data

import dev.gpuctl.app.vultr.Snapshot
import dev.gpuctl.app.vultr.SnapshotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAndSelectionTest {

    private fun snap(id: String, date: String, status: String = SnapshotStatus.COMPLETE) =
        Snapshot(id = id, dateCreated = date, status = status)

    @Test
    fun automaticSelection_picksNewestComplete() {
        val list = listOf(
            snap("old", "2026-11-01T00:00:00+00:00"),
            snap("newest-pending", "2026-12-10T00:00:00+00:00", SnapshotStatus.PENDING),
            snap("new", "2026-12-05T00:00:00+00:00"),
        )
        val r = SnapshotSelection.resolve(list, "") as SnapshotSelection.Result.Selected
        assertEquals("new", r.snapshot.id)
        assertTrue(r.automatic)
    }

    @Test
    fun automaticSelection_noCompleteSnapshot_isProblem() {
        val r = SnapshotSelection.resolve(listOf(snap("p", "2026-12-10T00:00:00+00:00", SnapshotStatus.PENDING)), "")
        assertTrue(r is SnapshotSelection.Result.Problem)
    }

    @Test
    fun configuredSelection_mustExistAndBeComplete() {
        val list = listOf(snap("a", "2026-12-01T00:00:00+00:00"), snap("b", "2026-12-02T00:00:00+00:00", SnapshotStatus.PENDING))
        assertEquals("a", (SnapshotSelection.resolve(list, "a") as SnapshotSelection.Result.Selected).snapshot.id)
        assertTrue(SnapshotSelection.resolve(list, "b") is SnapshotSelection.Result.Problem)
        assertTrue(SnapshotSelection.resolve(list, "gone") is SnapshotSelection.Result.Problem)
    }

    @Test
    fun parseVultrDate_handlesOffsetAndGarbage() {
        assertEquals(1_765_000_000L, parseVultrDate("2025-12-06T05:46:40+00:00")!!.epochSecond)
        assertEquals(null, parseVultrDate("not a date"))
    }

    @Test
    fun validation_requiresRegionPlanLabel() {
        val errors = SettingsValidation.validate(AppSettings(region = "", plan = "", label = " "))
        assertEquals(setOf("region", "plan", "label"), errors.keys)
    }

    @Test
    fun validation_acceptsTypicalSettings() {
        val s = AppSettings(
            region = "ewr",
            label = "stream-server",
            hostname = "stream.example.com",
            firewallGroupId = "1a2b3c4d-1234-4abc-8def-0123456789ab",
            sshKeyId = "",
        )
        assertEquals(emptyMap<String, String>(), SettingsValidation.validate(s))
        assertEquals("vcg-a16-6c-60g-16vram", s.plan)
        assertTrue("dry-run defaults to on", s.dryRun)
    }

    @Test
    fun validation_rejectsBadIdsAndHostname() {
        val errors = SettingsValidation.validate(
            AppSettings(region = "ewr", label = "x", hostname = "bad_host!", firewallGroupId = "nope", sshKeyId = "123", snapshotId = "zzz"),
        )
        assertEquals(setOf("hostname", "firewallGroupId", "sshKeyId", "snapshotId"), errors.keys)
    }

    @Test
    fun normalize_trims() {
        val n = SettingsValidation.normalize(AppSettings(region = " ewr ", label = " srv\n"))
        assertEquals("ewr", n.region)
        assertEquals("srv", n.label)
    }
}
