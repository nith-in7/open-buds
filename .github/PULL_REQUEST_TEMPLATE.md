## Summary

Describe what this pull request changes and why.

## Related Issue

Closes #(issue)

## Verification Checklist

- [ ] `./gradlew :protocol:test :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:lintPlayDebug :app:lintGithubDebug :app:assemblePlayDebug :app:assembleGithubDebug --no-daemon` passes locally.
- [ ] All code under `protocol/src/main/kotlin/` remains pure Kotlin/JVM with zero `android.*` or `androidx.*` imports.
- [ ] All outbound vendor commands are gated by `WriteGuard` (zero OTA/DFU/factory-reset/unverified commands).
- [ ] New Kotlin files include `// SPDX-License-Identifier: GPL-3.0-or-later`.
- [ ] No proprietary keys, tokens, binaries, or brand-owned assets are included.
- [ ] Tested on real hardware (list device model & Android version) or unit-tested with protocol fixtures.
