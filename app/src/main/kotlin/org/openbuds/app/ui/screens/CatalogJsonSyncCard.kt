// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openbuds.app.data.CatalogSyncStatus
import org.openbuds.app.data.DeviceCatalogSyncRepository
import org.openbuds.app.ui.components.ChipButton
import org.openbuds.app.ui.components.NothingCard
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.JsonLite
import org.openbuds.protocol.catalog.ModelSpec
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CatalogJsonSyncCard(
    deviceCatalog: DeviceCatalog,
    matchedModel: ModelSpec?,
    syncStatus: CatalogSyncStatus,
    onImportCatalogJson: (String) -> Unit,
    onResetCatalog: () -> Unit,
    onPreviewCatalogModel: ((ModelSpec) -> Unit)?,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val context = LocalContext.current
    var showRawJson by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var selectedBrand by remember { mutableStateOf("All") }
    var copiedJson by remember(deviceCatalog, matchedModel) { mutableStateOf(false) }
    var localReadError by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val maxBytes = DeviceCatalogSyncRepository.MAX_IMPORT_BYTES
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        error("Catalog JSON exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)")
                    }
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: error("Unable to open selected file")
        }.onSuccess { jsonText ->
            localReadError = null
            onImportCatalogJson(jsonText)
        }.onFailure { err ->
            localReadError = err.message ?: "Failed to read catalog JSON"
        }
    }

    NothingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("DEVICE JSON CATALOG (OFFLINE)", style = type.monoLabel, color = pal.accent)
            Text(
                "${syncStatus.modelCount} MODELS · v${syncStatus.schemaVersion}",
                style = type.monoLabel,
                color = pal.textSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        InfoRow("Source", syncStatus.sourceLabel)
        if (syncStatus.brandsLabel.isNotEmpty()) {
            InfoRow("Brands", syncStatus.brandsLabel)
        }
        InfoRow("Updated", syncStatus.updatedAt.ifEmpty { "Bundled" })
        InfoRow("Last Import", syncStatus.lastImportedAt)

        if (matchedModel != null) {
            Spacer(Modifier.height(8.dp))
            Text("ACTIVE MODEL CAPABILITIES (JSON)", style = type.monoLabel, color = pal.textSecondary)
            Spacer(Modifier.height(4.dp))
            InfoRow("Catalog Model", "${matchedModel.brand} ${matchedModel.modelName}")
            InfoRow("Protocol / Chip", "${matchedModel.protocolId} · ${matchedModel.chipset}")
            InfoRow("Form Factor", matchedModel.ui.formFactor.name)
            Text(
                "Features: ${matchedModel.features.joinToString(", ").ifEmpty { "universal" }}",
                style = type.bodySmall,
                color = pal.textPrimary,
            )
        }

        val displayError = localReadError ?: syncStatus.lastError
        if (displayError != null) {
            Spacer(Modifier.height(6.dp))
            Text(displayError, style = type.bodySmall, color = pal.accent)
        }

        Spacer(Modifier.height(10.dp))
        val hasJsonContent = matchedModel != null || deviceCatalog.models.isNotEmpty()
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChipButton(
                label = if (syncStatus.importing) "IMPORTING…" else "IMPORT JSON",
                selected = syncStatus.importing,
                onClick = {
                    if (!syncStatus.importing) {
                        filePicker.launch(arrayOf("application/json", "text/plain"))
                    }
                },
            )
            ChipButton("RESET BUNDLED", selected = false, onClick = {
                localReadError = null
                onResetCatalog()
            })
            if (hasJsonContent) {
                ChipButton(
                    label = if (showRawJson) "HIDE JSON" else if (matchedModel != null) "MODEL JSON" else "CATALOG JSON",
                    selected = showRawJson,
                    onClick = { showRawJson = !showRawJson },
                )
                ChipButton(
                    label = if (copiedJson) "COPIED JSON" else "COPY JSON",
                    selected = copiedJson,
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        val fullText = matchedModel?.let { JsonLite.format(it.toJsonValue(), pretty = true) }
                            ?: deviceCatalog.toJsonString(pretty = true)
                        cm?.setPrimaryClip(ClipData.newPlainText("OpenBuds Catalog JSON", fullText))
                        copiedJson = true
                    },
                )
            }
            if (onPreviewCatalogModel != null && deviceCatalog.models.isNotEmpty()) {
                ChipButton(
                    label = if (showModels) "HIDE MODELS" else "BROWSE ${deviceCatalog.models.size} MODELS",
                    selected = showModels,
                    onClick = { showModels = !showModels },
                )
            }
        }

        AnimatedVisibility(visible = showRawJson && hasJsonContent) {
            val preview = remember(deviceCatalog, matchedModel) {
                matchedModel?.let { JsonLite.format(it.toJsonValue(), pretty = true) }
                    ?: deviceCatalog.toJsonString(pretty = true).take(3500)
            }
            Column(modifier = Modifier.padding(top = 10.dp)) {
                Text(
                    preview,
                    style = type.monoLabel,
                    color = pal.textPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.surfaceElevated)
                        .border(1.dp, pal.hairline, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                )
            }
        }

        if (onPreviewCatalogModel != null && deviceCatalog.models.isNotEmpty()) {
            AnimatedVisibility(visible = showModels) {
                Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val filterOptions = remember(deviceCatalog) { listOf("All") + deviceCatalog.brands }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        filterOptions.forEach { brand ->
                            ChipButton(
                                label = brand.uppercase(),
                                selected = selectedBrand == brand,
                                onClick = { selectedBrand = brand },
                            )
                        }
                    }
                    val filtered = remember(deviceCatalog, selectedBrand) {
                        deviceCatalog.models.filter {
                            selectedBrand == "All" || it.brand.equals(selectedBrand, ignoreCase = true)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.id }) { spec ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(pal.surfaceElevated)
                                    .border(1.dp, pal.hairline, RoundedCornerShape(10.dp))
                                    .clickable { onPreviewCatalogModel(spec) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${spec.brand} · ${spec.modelName}",
                                        style = type.body,
                                        color = pal.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${spec.ui.formFactor.name} · ${spec.features.joinToString(", ")}",
                                        style = type.bodySmall,
                                        color = pal.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                ChipButton("DEMO", selected = false) { onPreviewCatalogModel(spec) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    val pal = LocalPalette.current
    val type = LocalType.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label.uppercase(),
            style = type.monoLabel,
            color = pal.textSecondary,
            maxLines = 1,
        )
        Text(
            text = value,
            style = type.monoValue,
            color = pal.textPrimary,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
