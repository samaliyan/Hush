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
Removed texts can be restored for 7, 14 or 30 days (7 by default).
The detection lab previews the rules without touching your inbox. Balanced keeps the 1.7 defaults.
Gentle requires more evidence. Strict also catches offers with links from non-mobile senders when smart detection is on.
Timed pauses last 1, 4 or 24 hours. Messages dated during the pause stay in the inbox.
SIM protection excludes selected Android subscription IDs from automatic removal. The list comes from SMS records,
not slot numbers. If you replace a SIM or Android assigns a new ID, check your selections again.
Manual cleanup remains available for excluded SIMs. Activity can be filtered by period and warnings. The app is in English and Persian.

## Safety and testing in 2.1

Dry run observes new messages for 1, 3 or 7 days. All removal paths are disabled until you
explicitly end the trial. Only local references and scores are retained for the session. Leaving
the trial discards its report and starts from the current inbox, without replaying trial messages.

Word rules match whole words by default. The other modes use *fragment*, ^prefix, $suffix or
=exact message. Recognized bank transactions, OTPs, receipts and confirmations take priority
over blocks. The activity log no longer stores body snippets. Older activity details are cleared
during the upgrade. Existing copies stay available.

Old message scans show removal candidates, review candidates and kept texts separately.
Quarantine supports search, score and SIM filters, ordering, similar messages, bulk actions
and optional notifications. The statistics on Home use the same local calendar days as Statistics.
The third number shows copies currently available.

## Detection

The default review and removal thresholds are 35 and 60 points. The detection lab previews the decision.
The score is evidence, not a probability. A score alone cannot bypass the eligibility checks.
Contact and allow rules take priority. Blocks never override recognized sensitive messages.
An unsubscribe footer without promotional evidence goes to review by default.

Quarantine is a review queue. Original texts stay in the system inbox. Only references, fingerprints
and scores are stored for pending items. An existing item stays pending across rule changes.
Keeping a text protects that occurrence. Removing it requires confirmation and a backup.
Review words route matching texts to the queue unless a higher-priority rule applies.

Learning keeps the sender, domain names, a pattern fingerprint and vote metadata on the device.
Variable digits and URL paths are normalized. The host remains part of the key. Optional SIM separation
has its own history. Older 2.0 patterns are disabled because their original domains cannot be recovered.
The management screen lets you mute a sender, vote on a pattern or forget it. Learned promotion to
automatic removal requires a net three positive votes. Weights drop to 75%, 50%, 25% and zero after
30, 60, 90 and 180 days. Confirmed review removals add 10 points. Keeping or restoring a text subtracts 10.
The adjustment is limited to ±30. Up to 2,000 patterns are retained. Learning can be disabled or reset.
Aggregated daily statistics contain no message text and cover up to 90 days from installation of 2.0.

## Build

GitHub Actions builds, tests and publishes every push to `main` (see `.github/workflows/build.yml`).
`tests/run_core.sh` runs the filter tests without Android. Run `bash tests/run_storage.sh` with Java 17+ to exercise the deletion and restore paths with an in-memory
SMS provider and SQLite. The script checks the hashes of two dependencies from Maven Central.
Set `HUSH_TEST_JARS` to a folder containing those jars for offline runs.
The full emulator test (`.github/workflows/ui-test.yml`)
must pass before a release is published; it can also be run by hand.
