# Tasks

- [x] Debrid-Link zip list rows publish empty files when `isZip` is true and the listed file is the zip placeholder. Expanded `ids=` records keep their real files. Add a provider test that list Play inputs have no zip file id, and details still expand.
- [x] Share-add bus uses replay and is consumed after Downloads applies the add. Add a JVM test that a late collector receives the held add.
- [x] Play handoff consumes the URL only after a completed launch or a handled launch error. Cancellation leaves `playUrl` set. Add a source or unit guard if practical; keep the URL out of saved state.
- [x] Page publish copies the fresh row into `filePicker` when kind and id match, keeping already loaded files when the list row omits them. Add a ViewModel test: open a downloading row, refresh it to Ready, sheet row is Ready.
- [x] Details Close stays enabled while Play is resolving and files exist. `dismissFilePicker` cancels the playback job. Add a ViewModel test that dismiss during a gated play leaves no URL.
- [x] Real-Debrid `addTorrent` sends raw torrent bytes. Extend `HttpRequest` with a raw body and cover it in the transport and provider tests.
- [x] Snapshot schema stores `accountKey` from account id and `addedAtEpochMs`. Restore requires service and account key match. Bump schema version so old snapshots are ignored. Update cache and restore tests.
- [x] Gates after review: focused tests, full JVM suite, lint. Phone chooser, share, and encrypted-storage checks still need a device.
