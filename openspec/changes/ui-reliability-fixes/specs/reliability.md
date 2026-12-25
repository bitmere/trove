# Reliability fixes

## Debrid-Link zip rows

- A seedbox list record with `isZip` true and a single zip placeholder SHALL publish a download whose `files` list is empty.
- Opening or playing that download SHALL load files through `getDownload`, which expands `seedbox/list?ids=`.
- An expanded record with real files SHALL keep those files even if `isZip` remains true.

## Share-add delivery

- A completed share-add SHALL remain available until Downloads consumes it.
- A collector that starts after the share activity finishes SHALL still receive that add once.
- After consumption, the same add SHALL NOT be delivered again.

## Play handoff

- The resolved play URL SHALL stay in ViewModel state until the player launch completes or a handled launch error is shown.
- A handled launch error SHALL clear the URL so Play is not left blocked.
- Cancellation of the handoff, including activity recreation, SHALL leave the URL available for retry.
- Process death SHALL still drop the URL. The URL SHALL NOT be written to saved state, logs, or error messages.

## Open details freshness

- While the details sheet is open, a list or poll update for the same kind and id SHALL replace the sheet's download row.
- Play on the sheet SHALL use that updated status and file list.
- If the list row omits files and the sheet already loaded files, the sheet SHALL keep those files.

## Cancelling Play

- Close and sheet dismiss SHALL remain available while a play request is in flight and the download already has files.
- Dismissing the sheet during that request SHALL cancel it and leave no play URL.

## Real-Debrid torrent upload

- `PUT /torrents/addTorrent` SHALL send the torrent bytes as the request body with content type `application/x-bittorrent`.
- The request SHALL NOT wrap those bytes in multipart form data.

## Account-bound library snapshot

- A saved library snapshot SHALL include an account key derived from the signed-in account id and added-at timestamp. The key SHALL NOT contain the credential.
- Restore SHALL require both the provider service and the account key to match the current connection.
- A snapshot from another account on the same service SHALL NOT be shown.
- An older schema snapshot SHALL be ignored.
