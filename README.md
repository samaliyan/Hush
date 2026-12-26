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
Removed texts can be restored for 7, 14, 30, 60 or 90 days (7 by default).
The detection lab previews the rules without touching your inbox. Balanced keeps the 1.7 defaults.
Gentle requires more evidence. Strict also catches offers with links from non-mobile senders when smart detection is on.
Timed pauses last 1, 4 or 24 hours. Messages dated during the pause stay in the inbox.
SIM protection excludes selected Android subscription IDs from automatic removal. The list comes from SMS records,
not slot numbers. If you replace a SIM or Android assigns a new ID, check your selections again.
Manual cleanup remains available for excluded SIMs. Activity can be filtered by period and warnings. The app is in English and Persian.

## Hush 2.3

The filter examines message sections before promotional signals. Recognized sensitive, mixed and suspicious messages stay in the inbox. Review takes precedence over an automatic removal rule. These are local heuristics, so use **Advanced controls → Profiles and categories → Quarantine only** if you want to decide before deletion. Suspicious link warnings are not verdicts about a site's safety.

Long-press a rule heading to reorder it. The rule menu also offers priority controls, copying, editing, toggling and preview. Preview compares sampled decisions, not actual deletions. Sender presets replace earlier exact-sender policies. Older broad rules can still be displayed in the rule list. Advanced settings history stores up to 40 local snapshots. A settings restore changes future behavior. Reopening kept groups and restoring deleted groups are separate actions and do not roll back training votes.

The delay queue uses the original row identity and rechecks eligibility when due. Scheduling depends on Android. A clock delay is not guaranteed. If a restore was interrupted, use Recovery center to compare inbox counts. Closing an ambiguous operation retains a pinned backup. Check Messages before retrying to avoid another copy.

Campaigns use local fingerprints of normalized words and hosts over seven days. Similarity can only lower an advertising score. Sender history can be switched off and past records cleared separately. History retention options are 1, 7, 30 and 90 days. Settings snapshots and training have their own clear controls. Settings transfer accepts 2.2 and 2.3 files, previews counts and transfers active rules. Device-specific settings, profiles and SMS are not transferred.

The Android 15 job runs the full SMS suite. API 26, 29, 31, 33, 34 and 36 run compatibility checks. JVM tests include synthetic message variants, interrupted restores and pressure tests up to 250,000 rows. They do not measure accuracy on personal inboxes.

## Advanced controls in 2.2

Open **Advanced controls** under Messages. Prioritized rules match sender, number prefix, text, domain, subscription ID, score, local hour, link presence and original decision. Separate alternative phrases with commas. The preview checks up to 1,250 recent inbox rows and counts conflicting outcomes in that sample. The first matching rule applies after protected decisions. Confidence labels are heuristics. They are not measured probabilities.

Removal is immediate by default. Delays are minimum waits and Android may schedule a later sweep. Pending items can be kept in the delay screen. Manual mode sends new removal candidates to quarantine. Select-all applies to the current quarantine page. Pin a backup to exclude it from expiry and bulk clearing. When Android cannot confirm a restored row, the backup remains available. Check the inbox before retrying.

Sender history stores sender, time, SIM and classification locally for up to 90 days, including classifications made while paused. Trends count those classifications separately from actual removals. No SMS bodies are in this history. Clear history and reports under Privacy and transfer. The daily activity log has separate controls. Individual training votes age independently, with up to three active votes per pattern. New positive and negative counters start at upgrade.

Optional app lock uses strong biometrics or the device credential on Android 11+, and the device credential on older releases. Preview masking blocks screenshots and hides message previews until tapped. Encrypted export transfers the rule lists, advanced rules, detection options, thresholds, delay and retention settings. It excludes SMS, learning, history, device lock and SIM exclusions. Import replaces those settings. Keep the passphrase separately.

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
