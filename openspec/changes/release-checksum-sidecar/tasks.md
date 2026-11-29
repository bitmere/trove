# Release checksum sidecar tasks

- [ ] Update `core/src/main/java/app/trove/debrid/core/update/ReleaseManifestParser.kt` for strict asset digest parsing and uninterpreted notes.
- [ ] Cover digest, fallback, notes, and asset validation in `core/src/test/java/app/trove/debrid/core/update/ReleaseManifestParserTest.kt`.
- [ ] Update `app/src/test/java/app/trove/debrid/UpdateCheckTest.kt` and `app/src/test/java/app/trove/debrid/ApkDownloadTest.kt` for digest-first and sidecar-only hash sources.
- [ ] Update `tools/release_gate.py` for pointer notes, sidecar generation, recovery, two-asset publication, and public verification.
- [ ] Update and run `tools/test_release_gate.py`, including real sha256sum verification and lifecycle readback cases.
- [ ] Update `docs/DISTRIBUTION.md` with the notes and two-asset contract.
- [ ] Review the complete diff before coordinator-run Gradle gates; keep `version.properties`, `CHANGELOG.md`, and `.github/workflows/release.yml` unchanged.
