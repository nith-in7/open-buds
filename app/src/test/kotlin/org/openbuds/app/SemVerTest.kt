// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SemVerTest {
    @Test
    fun `compares release tags accurately`() {
        assertTrue(SemVer.isNewer("v0.2.0", "0.1.0"))
        assertTrue(SemVer.isNewer("v1.0.0", "0.9.9"))
        assertTrue(SemVer.isNewer("0.1.1", "0.1.0"))
        assertTrue(SemVer.isNewer("v0.1.0", "0.1.0-beta1"))
        assertFalse(SemVer.isNewer("v0.1.0", "0.1.0"))
        assertFalse(SemVer.isNewer("v0.0.9", "0.1.0"))
        assertFalse(SemVer.isNewer("v0.2.0-rc1", "0.2.0"))
    }
}
