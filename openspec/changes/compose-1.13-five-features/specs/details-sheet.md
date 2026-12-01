# Download details sheet

## Added requirement

- On Android 12 and later with cross-window blur enabled, the details
  sheet blurs the window behind it by 8 dp on normal-memory devices.
  It retains its existing Material scrim in light and dark themes.
- On Android 11 and earlier, low-RAM devices, or when the system does
  not draw cross-window blur, the Material scrim provides separation.
- The existing Material sheet dismissal behavior applies, including
  hiding the sheet before opening the player chooser.
