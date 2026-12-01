# Compose 1.13 follow-up for Downloads

Add a light backdrop blur to download details where Android supports it,
with the existing Material scrim on every device. Configure a small
prefetch window for the Downloads lists and use computed state for two
cheap scroll calculations. Capture screenshots and UI hierarchies on
instrumented Compose test failures.

The details sheet uses Material's own dismissal flow, so the
`CapturedAnimatedVisibility` migration does not apply.
