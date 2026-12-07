# Download media identity

## Modified requirement

- Parsing a download name on Android preserves the priority of years from 1900
  to 2099 wrapped in parentheses, brackets, or braces, with optional inner spaces.
- A download cover with a brace-wrapped year composes and shows its parsed
  title and year. CI exercises this path on an Android emulator.
