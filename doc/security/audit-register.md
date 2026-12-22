# BaaSSH 1.0 Audit Register

Status values: `open`, `fixed`, `accepted` (with reason), or `not-a-finding`.
Every `fixed` row names the test that pins it.

The audit started from the 0.9.0 posture described in the security design. Rows
seeded `open` with severity `High` stay that way until their verification exists
and passes.

| ID | Requirement | Finding | Severity | Status | Test or reason |
| --- | --- | --- | --- | --- | --- |
| SR-1 | Host key verdict blocks auth | Not yet verified in the 1.0 audit | High | open | |
| SR-2 | Modern SSH algorithm preferences | Not yet verified in the 1.0 audit | High | open | |
| SR-11 | Post-quantum readiness recorded | Not yet verified in the 1.0 audit | Medium | open | |
| SR-3 | Bounded, authorized agent forwarding | Not yet verified in the 1.0 audit | High | open | |
| SR-4 | Installer verifies signer and versionCode | Not yet verified in the 1.0 audit | High | open | |
| SR-5 | Download URL and redirect allow-list | Not yet verified in the 1.0 audit | High | open | |
| SR-6 | No secrets or identifiers in logs/notifications/recents | Not yet verified in the 1.0 audit | Medium | open | |
| SR-7 | App lock cannot be bypassed | Not yet verified in the 1.0 audit | High | open | |
| SR-8 | Native binary hardening | Not yet verified in the 1.0 audit | High | open | |
| SR-9 | CI gates | Not yet verified in the 1.0 audit | Medium | open | |
| SR-10 | Release checksum, SBOM, signer verification | Not yet verified in the 1.0 audit | High | open | |

## Exit criteria for 1.0.0

- [ ] No `open` Critical or High rows.
- [ ] Every SR-1..SR-11 verification exists and passes.
- [ ] Full gate run recorded: unit tests, lint, native build +
      `check-native.sh`, instrumentation suite on the fixture server, release
      workflow dry run.
- [ ] README and SECURITY.md updated to match what was actually done.
