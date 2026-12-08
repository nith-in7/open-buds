// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.boat

import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.catalog.ModelSpec

/** Backward-compatible typealiases pointing to brand-agnostic [DeviceCatalog]. */
typealias BoatModelSpec = ModelSpec
typealias BoatCatalog = DeviceCatalog

object BoatCatalogParser {
    fun loadBundled(): DeviceCatalog = DeviceCatalogParser.loadBundled()
    fun parse(jsonText: String, sourceOverride: String? = null): DeviceCatalog =
        DeviceCatalogParser.parse(jsonText, sourceOverride)
}
