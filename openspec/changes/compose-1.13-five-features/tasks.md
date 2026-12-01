# Tasks

- [x] Add platform blur behind the details sheet and retain its Material scrim.
- [x] Trace dismissal and confirm the sheet is not an AnimatedVisibility exit.
- [x] Configure a bounded prefetch window on the Downloads LazyColumn.
- [x] Switch the settled scroll position and go-to-top state to computedStateOf.
- [x] Enable screenshot and hierarchy capture through instrumentation arguments.
- [x] Review the UI changes from source and run the Impeccable detector.
- [ ] Run focused tests, the full suite, and lint in the coordinator's environment.
- [ ] Verify details blur on supported Android 12+ hardware, including system
  blur disabled, and the scrim-only path on earlier Android or low-RAM hardware.
- [ ] Verify details dismissal and player chooser handoff, and check tab scroll
  restoration, pagination, and the go-to-top button on a phone.
- [ ] Confirm a failing instrumented Compose rule exports both artifacts.
