# Security Policy

Project maintainers and community contributors take security issues seriously.
Efforts to disclose potential issues responsibly are appreciated, and viable
contributions will be acknowledged.
To aid investigation of any reported vulnerabilities, please follow the
[reporting guidelines](#reporting-guidelines) when submitting your findings.

## Reporting Guidelines

To report a suspected security issue, use private vulnerability reporting.

1. Click the `Security` tab
1. Click the `Report a vulnerability` button

Then provide the following information with suspected security issues:

* Your name and affiliation
* Version/build-date of project
* Issue description
* Steps to reproduce the issue
* Current public knowledge of this vulnerability (for example, related CVE,
security advisory, and so on), if known

The project release notes contain acknowledgments for contributors who provide
security-related insights in their commits.

Do not open a public issue. Please allow time for a fix before public
disclosure. Remove credentials, hostnames, and terminal contents from logs
before sending them.

## Scope

This policy covers the Android app, its native layer under `native/`, and the
test fixtures in this repository. Report third-party dependency issues
(libssh2, OpenSSL, libghostty-vt) upstream as well when applicable.

Supported versions: 1.x.

Audit status: self-assessed against the 1.0 threat model, not independently
audited. Threat model: `doc/security/threat-model.md`. Finding status and
remaining device checks: `doc/security/audit-register.md`.
