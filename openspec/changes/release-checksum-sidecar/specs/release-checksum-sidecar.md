# Release checksum sidecar specification

## Requirement: digest-first updater integrity

The parser SHALL use the APK asset digest only when it matches
`sha256:[0-9a-f]{64}` exactly. A present malformed digest SHALL throw
`InvalidReleaseAssets`. A missing digest SHALL produce an empty hash so the
existing downloader uses the strict sidecar. Sidecar URL and exact size
validation SHALL remain mandatory when that asset is listed.

### Scenario: valid digest

Given a valid APK digest, the updater SHALL offer its hex hash without fetching
a checksum, including when no sidecar is listed.

### Scenario: malformed digest

Wrong prefixes, uppercase hex, wrong lengths, whitespace, and non-string
values SHALL fail closed even when a valid sidecar is listed.

### Scenario: missing digest

A missing digest with a valid sidecar SHALL use the fetched sidecar hash.
Without either source, the update SHALL fail closed.

### Scenario: notes hash ignored

Valid, malformed, or repeated `SHA-256:` lines in notes SHALL remain displayed
and SHALL never supply a hash or cause hash validation errors. The parser SHALL
remove only the terminal version-code trailer from the displayed notes,
retaining existing trailing-whitespace normalization.

## Requirement: canonical sidecar and clean notes

The gate SHALL generate `<APK>.sha256` containing exactly the lowercase hash,
two spaces, the APK filename, and a newline. It SHALL execute
`sha256sum -c <APK>.sha256` in the artifact directory and require success,
then re-read and compare the sidecar bytes.

### Scenario: generated sidecar verification

If the checksum command fails or the sidecar changes, publication SHALL stop.

### Scenario: public notes

Notes SHALL equal the reviewed changelog section, clean-install guidance,
a `Verify: sha256sum -c Trove-v<version>.apk.sha256` pointer, and one terminal
`Android-Version-Code:` line, with the gate's defined blank-line separators.
The gate SHALL reject changelog lines starting with `SHA-256:` or `Tests:`,
including indented lines. The exact version heading requirement SHALL remain.

## Requirement: two-asset publication and recovery

Publication SHALL require exactly the APK and its checksum sidecar, unique
names and IDs, uploaded state, valid tag-bound URLs, bounded APK size, and
sidecar size of 67 plus the APK filename length. Partial drafts MAY be resumed.
Existing assets SHALL never be overwritten; both assets SHALL be read back
against local bytes before and after publication.

### Scenario: recover an APK

Recovery SHALL verify the APK signer and compare any sidecar against the
downloaded APK hash. A draft without a sidecar MAY reuse its APK; a published
release without one SHALL fail. Divergent sidecar bytes SHALL fail in either
state. Missing-APK rebuild protections SHALL remain.

### Scenario: public verification

Anonymous verification SHALL require both asset names, exact notes and sizes,
exact downloaded sidecar bytes, the approved APK digest, and existing signer
verification. Missing or divergent sidecars SHALL fail. Published reruns SHALL
perform only remote reads.

## Requirement: authenticity unchanged

APK signing, `UpdatePolicy.RELEASE_CERT`, `verify_apk`, and Android same-key
install enforcement SHALL remain unchanged. No GPG/Sigstore integration SHALL
be introduced.

### Scenario: signer mismatch

An APK with matching checksum bytes but an unapproved signer SHALL continue to
fail the existing signer checks.
