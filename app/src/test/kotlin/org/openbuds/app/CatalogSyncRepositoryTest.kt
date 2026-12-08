// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class CatalogSyncRepositoryTest {
    @Test
    fun `imports local JSON to disk cache, rejects oversized payloads, and resets cleanly`(@TempDir tmpDir: Path) = runTest {
        val importedPayload = """
            {
              "schemaVersion": 2,
              "updatedAt": "2026-12-02",
              "models": [
                {
                  "id": "custom_test_buds",
                  "brand": "boAt",
                  "modelName": "Airdopes Imported X",
                  "protocolId": "bes_tota_v2",
                  "features": ["anc", "ambient", "beast_mode", "touch_customization"]
                }
              ]
            }
        """.trimIndent()

        val repo = DeviceCatalogSyncRepository(
            filesDir = tmpDir.toFile(),
            prefs = null,
        )
        assertTrue(repo.catalog.value.models.size >= 50)

        val result = repo.applyJsonPayloadAsync(importedPayload)
        assertTrue(result.isSuccess)
        assertEquals(1, repo.catalog.value.models.size)
        assertEquals("Imported Local JSON", repo.syncStatus.value.sourceLabel)
        assertEquals("Airdopes Imported X", repo.findModel("Airdopes Imported X")?.modelName)

        // New instance on same filesDir automatically reloads persisted imported JSON cache
        val reloaded = DeviceCatalogSyncRepository(filesDir = tmpDir.toFile(), prefs = null)
        assertEquals(1, reloaded.catalog.value.models.size)
        assertEquals("Airdopes Imported X", reloaded.findModel("Airdopes Imported X")?.modelName)

        // Rejects oversized payloads safely
        val oversized = " ".repeat(DeviceCatalogSyncRepository.MAX_IMPORT_BYTES + 1)
        val failResult = reloaded.applyJsonPayloadAsync(oversized)
        assertTrue(failResult.isFailure)
        assertNotNull(reloaded.syncStatus.value.lastError)

        // Reset removes cache and restores bundled catalog
        reloaded.resetToBundled()
        assertTrue(reloaded.catalog.value.models.size >= 50)
        assertEquals("Bundled Offline JSON", reloaded.syncStatus.value.sourceLabel)
    }
}
