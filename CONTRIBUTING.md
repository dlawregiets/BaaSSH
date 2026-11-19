# Contributing

Thanks for helping with BaaSSH. By contributing you agree that your
contributions are licensed under the Apache License 2.0 (see `LICENSE`).

## Before you start

- Read `README.md` for prerequisites and the native dependency layout.
- Open an issue before larger changes so the approach can be discussed.
- Do not include signing material, keystores, real credentials, hostnames, or
  terminal contents in commits, issues, or screenshots.

## Build and test

```bash
./scripts/build-native.sh x86_64
./scripts/build-native.sh arm64-v8a
./gradlew test :app:assembleDebug
```

Instrumentation tests need the SSH fixtures described in `README.md`:

```bash
./scripts/test-ssh-server.sh start
./gradlew :app:connectedDebugAndroidTest
./scripts/test-ssh-server.sh stop
```

When you change native code, rebuild both ABIs. The build script checks the
16 KB LOAD alignment of the generated library and fails if it regresses.

Add or update tests for behavior changes. Pure logic belongs in JVM tests;
anything that touches the terminal engine, database, Keystore, or SSH transport
belongs in instrumentation tests.

## Style

- Kotlin and Compose conventions, four-space indentation, no wildcard imports.
- Keep changes focused; avoid refactors unrelated to the change.
- Commit subjects are imperative and prefixed with `feat:`, `fix:`, `chore:`,
  or `docs:`.

## Pull requests

Describe the behavior change, list the tests you ran, and note any manual
verification. Keep pull requests small enough to review in one sitting.

## Security

Do not open public issues for vulnerabilities. Follow `SECURITY.md`.
