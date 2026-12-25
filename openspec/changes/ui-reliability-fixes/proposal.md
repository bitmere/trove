# UI and playback reliability fixes

A review of Trove 0.1.47 found seven code-proven reliability gaps in open, play, share-add, torrent-file upload, and library restore. This change fixes those paths without adding destinations, providers, or dependencies.

## Fixes

1. Debrid-Link list rows that are zip placeholders keep an empty file list, so Play and details load the expanded files through the existing `getDownload` path.
2. A share-add is held until Downloads consumes it, so a cold start after sharing still inserts the new row.
3. A cancelled Play handoff keeps the resolved URL in the ViewModel so activity recreation can retry. Process death still drops the URL.
4. An open details sheet follows the latest list row for the same download.
5. Close stays available while Play is resolving, and dismiss cancels that play request.
6. Real-Debrid torrent files are uploaded as a raw PUT body.
7. The library snapshot is bound to the signed-in account identity, not only the provider service.

Out of scope: provider-name auth copy, Settings player MIME discovery, sticky Play with… on multi-file sheets, and snackbar/sheet error duplication.
