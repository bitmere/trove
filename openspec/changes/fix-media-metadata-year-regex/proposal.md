# Fix the media metadata launch crash

When the first download cover asks for its local identity, Android ICU rejects
the unescaped closing brace in the grouped-year regex and metadata
initialization crashes. Add one regex escape to preserve grouped-year matching.

Check the other regex literals for ICU syntax failures and run a Compose
regression test for the first download cover on an Android emulator in CI.
