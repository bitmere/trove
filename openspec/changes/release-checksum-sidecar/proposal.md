# Release checksum sidecar

## Problem

Release integrity currently depends on a hash embedded in public notes.
Notes should describe changes while machine-readable asset metadata and a
standard checksum file provide the expected hash.

## Change

Use the APK asset's strict GitHub API digest first, with the existing strict
sidecar fallback only when the digest is absent. Preserve notes as display
text without interpreting hash lines. Generate and verify a per-APK sidecar,
publish and read back both assets, and put only a verification pointer in notes.
Reject reserved hash and test-summary markers in changelog sections.

## Scope

Update the core manifest parser, release gate, focused tests, distribution
documentation, and this specification. Keep core Android-free and add no
dependencies. APK signer verification and the install guard remain unchanged;
no GPG/Sigstore integration is included. No workflow change, release action,
CHANGELOG.md entry, or version bump belongs to this change. The next bump PR
adds the `## 0.1.44` entry; version.properties remains at 0.1.43.
