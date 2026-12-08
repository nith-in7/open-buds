// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.catalog.JsonLite
import org.openbuds.protocol.catalog.ModelSpec
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CatalogSyncStatus(
    val sourceLabel: String = "Bundled Offline JSON",
    val schemaVersion: Int = 2,
    val modelCount: Int = 0,
    val brandsLabel: String = "",
    val updatedAt: String = "",
    val lastImportedAt: String = "Offline only",
    val importing: Boolean = false,
    val lastError: String? = null,
)

/**
 * Fully offline repository managing OpenBuds' bundled multi-brand JSON device catalog
 * with optional user-initiated local JSON file/payload import and atomic disk caching.
 */
class DeviceCatalogSyncRepository(
    filesDir: File,
    private val prefs: SharedPreferences? = null,
) {
    constructor(context: Context) : this(
        filesDir = context.filesDir,
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val cacheFile = File(filesDir, CACHE_FILE_NAME)

    private val _catalog = MutableStateFlow(loadInitialCatalog())
    val catalog: StateFlow<DeviceCatalog> = _catalog.asStateFlow()

    private val _syncStatus = MutableStateFlow(
        CatalogSyncStatus(
            sourceLabel = if (_catalog.value.source == "imported") "Cached Imported JSON" else "Bundled Offline JSON",
            schemaVersion = _catalog.value.schemaVersion,
            modelCount = _catalog.value.models.size,
            brandsLabel = _catalog.value.brands.joinToString(", "),
            updatedAt = _catalog.value.updatedAt,
            lastImportedAt = prefs?.getString(KEY_LAST_IMPORTED_AT, "Offline only") ?: "Offline only",
        ),
    )
    val syncStatus: StateFlow<CatalogSyncStatus> = _syncStatus.asStateFlow()

    fun findModel(btName: String): ModelSpec? = _catalog.value.findModel(btName)

    fun exportFullCatalogJson(pretty: Boolean = true): String =
        _catalog.value.toJsonString(pretty = pretty)

    fun exportModelJson(btName: String, pretty: Boolean = true): String? {
        val model = findModel(btName) ?: return null
        return JsonLite.format(model.toJsonValue(), pretty = pretty)
    }

    fun applyJsonPayload(rawJson: String, sourceLabel: String = "Imported Local JSON"): Result<DeviceCatalog> {
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES) {
            val msg = "Catalog JSON exceeds maximum allowed size (${MAX_IMPORT_BYTES / (1024 * 1024)} MB)"
            _syncStatus.update { it.copy(importing = false, lastError = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        return runCatching {
            val parsed = DeviceCatalogParser.parse(rawJson, sourceOverride = "imported")
            commitCatalog(parsed, sourceLabel)
        }.onFailure { err ->
            _syncStatus.update { it.copy(importing = false, lastError = err.message ?: "Invalid catalog JSON") }
        }
    }

    suspend fun applyJsonPayloadAsync(
        rawJson: String,
        sourceLabel: String = "Imported Local JSON",
    ): Result<DeviceCatalog> {
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES) {
            val msg = "Catalog JSON exceeds maximum allowed size (${MAX_IMPORT_BYTES / (1024 * 1024)} MB)"
            _syncStatus.update { it.copy(importing = false, lastError = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        _syncStatus.update { it.copy(importing = true, lastError = null) }
        return runCatching {
            val parsed = withContext(Dispatchers.IO) {
                val catalog = DeviceCatalogParser.parse(rawJson, sourceOverride = "imported")
                writeCacheAtomic(catalog.toJsonString(pretty = false))
                catalog
            }
            commitCatalog(parsed, sourceLabel, writeCache = false)
        }.onFailure { err ->
            _syncStatus.update { it.copy(importing = false, lastError = err.message ?: "Invalid catalog JSON") }
        }
    }

    fun resetToBundled(): DeviceCatalog {
        if (cacheFile.exists()) cacheFile.delete()
        prefs?.edit { remove(KEY_LAST_IMPORTED_AT) }
        val bundled = DeviceCatalogParser.loadBundled()
        _catalog.value = bundled
        _syncStatus.update {
            it.copy(
                importing = false,
                sourceLabel = "Bundled Offline JSON",
                schemaVersion = bundled.schemaVersion,
                modelCount = bundled.models.size,
                brandsLabel = bundled.brands.joinToString(", "),
                updatedAt = bundled.updatedAt,
                lastImportedAt = "Offline only",
                lastError = null,
            )
        }
        return bundled
    }

    suspend fun resetToBundledAsync(): DeviceCatalog = withContext(Dispatchers.IO) {
        resetToBundled()
    }

    private fun commitCatalog(
        parsed: DeviceCatalog,
        sourceLabel: String,
        writeCache: Boolean = true,
    ): DeviceCatalog {
        if (writeCache) writeCacheAtomic(parsed.toJsonString(pretty = false))
        val nowLabel = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        prefs?.edit { putString(KEY_LAST_IMPORTED_AT, nowLabel) }
        _catalog.value = parsed
        _syncStatus.update {
            it.copy(
                importing = false,
                sourceLabel = sourceLabel,
                schemaVersion = parsed.schemaVersion,
                modelCount = parsed.models.size,
                brandsLabel = parsed.brands.joinToString(", "),
                updatedAt = parsed.updatedAt,
                lastImportedAt = nowLabel,
                lastError = null,
            )
        }
        return parsed
    }

    private fun loadInitialCatalog(): DeviceCatalog {
        if (cacheFile.exists()) {
            runCatching {
                DeviceCatalogParser.parse(cacheFile.readText(), sourceOverride = "imported")
            }.getOrNull()?.let { return it }
        }
        return DeviceCatalogParser.loadBundled()
    }

    private fun writeCacheAtomic(jsonText: String) {
        val tmp = File(cacheFile.parentFile, "$CACHE_FILE_NAME.tmp")
        tmp.writeText(jsonText)
        if (!tmp.renameTo(cacheFile)) {
            cacheFile.writeText(jsonText)
            tmp.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "openbuds_device_catalog"
        private const val KEY_LAST_IMPORTED_AT = "last_imported_at"
        private const val CACHE_FILE_NAME = "device_catalog_imported.json"
        const val MAX_IMPORT_BYTES = 2 * 1024 * 1024 // 2 MB cap
    }
}
