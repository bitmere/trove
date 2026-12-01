# Progressive blur on the download details poster

Upgrade to Compose BOM `2026.11.01` and compile SDK 37.1. Use Compose 1.13's
progressive blur on the poster beside the download title. On Android 13 and
later, the artwork stays sharp in the top half and gradually blurs toward
the bottom within its rounded frame. On earlier Android versions, the
poster renders unblurred.
