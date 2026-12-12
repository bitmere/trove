## ADDED Requirements

### Requirement: Readable details artwork

The download details sheet SHALL show a larger, clear poster when artwork is available. The sheet background may be softened, but the poster image itself SHALL remain sharp.

#### Scenario: Open a detail with artwork

- **WHEN** the user opens a download with a poster
- **THEN** the details page shows the artwork at a larger size than the Downloads row, with the poster image unobscured by blur

### Requirement: Playback remains available while scrolling

A ready download with playable files SHALL keep a playback affordance within reach while the details content scrolls. Multiple playable files SHALL retain independently selectable play actions.

#### Scenario: Read a long single-file detail

- **WHEN** the user scrolls the details of a ready single-file download
- **THEN** the playback control remains available and plays that file

#### Scenario: Read a long multi-file detail

- **WHEN** the user scrolls the details of a ready multi-file download
- **THEN** the persistent control lets the user choose any visible playable file without guessing which one will start
- **AND** the app preserves existing busy-state and per-file playback behavior
