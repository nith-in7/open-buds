# Security & Hardware Safety Policy

## Hardware Safety Scope

Because OpenBuds communicates directly with Bluetooth audio hardware over RFCOMM and BLE GATT, **unsafe protocol writes can potentially disrupt or damage user hardware**. We treat the following as high-priority safety/security issues:

- Any bypass or gap in `WriteGuard` allowing unverified opcodes.
- Any accidental or undocumented OTA/DFU firmware flashing, bootloader, or factory-reset command.
- Arbitrary file read/write or oversized payload handling during offline JSON catalog import.
- Unintended network access (`play` flavor declares zero `INTERNET` permission; `github` flavor only queries `api.github.com/repos/nith-in7/open-buds/releases/latest` on explicit user tap).

## Reporting a Vulnerability

Please **do not** open a public issue for security vulnerabilities or dangerous protocol opcodes.

Instead, report vulnerabilities privately through **GitHub Security Advisories** ("Security" tab -> "Report a vulnerability" in this repository). Include:

1. Affected driver or component (`:protocol` or `:app`).
2. Steps or packet bytes to reproduce the issue.
3. Potential impact (hardware safety, denial of service, or privilege/data exposure).

We will acknowledge reports and work with you on a fix before public disclosure.
