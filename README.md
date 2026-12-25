# Hush

Android app that removes advertising text messages (SMS) automatically, while your normal messaging app
(Google Messages, Samsung Messages …) stays the default app for reading and sending texts.

## How it works

Android lets only the default messaging app delete texts. The permission behind it is the hidden
`WRITE_SMS` app-op, which can be given to Hush once from a computer:

```
adb shell appops set io.github.samaliyan.hush WRITE_SMS allow
```

It stays after restarts and app updates. The app shows step-by-step instructions (Permission to remove), also for
doing it without a computer on Android 11 and newer.

A text is removed when it has an unsubscribe code (لغو۱۱, لغو 11 …), comes from a bulk line (numbers starting with
1000, 2000, 3000, 5000, 9000) and advertises something, matches your Block lists, or reads like advertising (offer
words such as تخفیف، قسط، هدیه together with a link or emojis; "Smart detection").
Login codes, bank texts, notices about your orders, bills and appointments, texts from contacts and your Allow lists
are kept, also with an unsubscribe code. No filter is perfect: a notice with an unsubscribe code and no word that Hush
knows can still be removed.
Only texts that arrive after setup are removed automatically; older ones only through "Clean up old texts".
Removed texts are copied into the app for 7 days and can be restored. The app is in English and Persian.

## Build

GitHub Actions builds, tests and publishes every push to `main` (see `.github/workflows/build.yml`).
`tests/run_core.sh` runs the filter tests without Android. Run `bash tests/run_storage.sh` with Java 17+ to exercise the deletion and restore paths with an in-memory
SMS provider and SQLite. The script checks the hashes of two dependencies from Maven Central.
Set `HUSH_TEST_JARS` to a folder containing those jars for offline runs.
The full emulator test (`.github/workflows/ui-test.yml`)
must pass before a release is published; it can also be run by hand.
