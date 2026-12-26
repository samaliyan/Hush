# Changelog

## 2.3

- Protect mixed Persian and English service messages before advertising and manual filters. Review wins over automatic removal. Match equivalent phone formats consistently.
- Manage rule priorities, conflicts, profiles, category preferences, settings history and repeated campaigns in Advanced controls.
- Reschedule or cancel pending removals, reopen grouped decisions and inspect unresolved restores without losing the backup.
- See last successful checks, decision evidence, historical thresholds and local sender outcomes. Adjust privacy, automatic lock and retention settings.
- Add Android 8 through 16 coverage on seven emulator versions and exercise a 250,000-row synthetic inbox.

## 2.2

- Verify each restored copy against its own SMS row. Keep ambiguous operations for review. Protect paused messages and recognize reused inbox IDs.
- Protect more Persian bank, recovery, delivery and service messages. Inspect confidence and saved decisions in paged quarantine and dry run.
- Open Advanced controls for priority rules, local previews, removal delays, manual review, sender history and device health.
- Search, pin and restore selected copies. Retain backups for up to 90 days. Compare periods and inspect trends by sender, SIM and hour.
- Age votes independently, undo the last vote and limit repeated batch training. Enable optional device authentication, preview masking and encrypted settings transfer.

## 2.1

- Protect recognized bank transactions, login codes and service confirmations before block rules. Use whole-word matching by default and choose other matching modes.
- Preview a 1, 3 or 7 day dry run. Removal stays off until you explicitly exit. Inspect the score breakdown and review older messages separately.
- Search, filter, sort and select quarantine items. Review similar messages, manage senders and opt into private notifications.
- Review or correct local learning, isolate SIMs and domains, and reduce the weight of older choices. Prior domain-blind patterns are disabled.
- Preserve duplicate messages separately, recheck inbox metadata and permissions before removal and recover unfinished operations.
- Align daily statistics and stop recording message snippets. Previous activity details are cleared on upgrade. Existing message backups are retained.

## 2.0

- Preview evidence scores from 0 to 100. Set separate thresholds for review and eligible automatic removals.
- Review uncertain texts in Quarantine. Originals stay in the inbox until you decide. Confirmed removals can be restored.
- Teach Hush offline by keeping, removing or restoring messages. Disable or reset learning at any time.
- Route selected words to review alongside existing allow and block lists.
- View 7, 30 and 90 day reports with daily removal charts and reasons. Counts start with this update.

## 1.8

- Try a sender and message in the detection lab. Compare the verdicts and see which signals were present.
- Choose Gentle, Balanced (the previous default), or Strict sensitivity.
- Keep removed texts for 7, 14 or 30 days. Shortening the period requires confirmation.
- Pause automatic removal for 1, 4 or 24 hours, or resume early.
- Filter activity by time or warnings and review exact timestamps.
- Identify SIMs by Android subscription ID and exclude selected SIMs from automatic removal without extra permissions.

## 1.7

- Keep Persian order confirmations and scheduled visits even when they mention promotions or include emojis.
- Require a successful first inbox read, resume older pages and recheck the pause switch before deletion.
- Coordinate copy clearing, expiry, restoration and removal. Recheck sender, SIM and contents before deleting.
- Preserve the original SIM, sent time, read and seen flags for new copies when supported by the SMS provider.
  Existing copies use the previous defaults. Retry incomplete restores without inserting the same SMS twice.
- Protect specific restored messages in SQLite, prune stale entries and count failures across every restore page.
- Match visible notifications by sender and timestamp. For hidden Android 15 alerts, check for a unique deletion and no retained SMS at that exact time.
- Add filter, storage and emulator regression scenarios.

## 1.6

After a second full review:

- Real texts from 1000, 2000, 3000 and 5000 numbers (appointments, orders, bills, schools, flights) are no longer removed. The number alone is not enough any more; the text must also advertise something.
- Login codes, bank texts and notices are kept even when they end with "لغو11", which is required in service texts too.
- Texts that were already on the phone are never removed by themselves. Only "Clean up old texts" removes them, after you see the list and confirm. New rules apply to new texts only.
- Restore a whole clean-up with one button. "Removed texts" shows all copies, not only the newest 1000, and they are deleted after 7 days even if you never open the app.
- New: Persian, right to left. The language can be chosen in Settings.
- Setup shows the steps for your phone's brand, a way without a computer (Android 11+), and what to do when Android says "Restricted setting".
- Hush tells you when it can no longer remove texts, and warns about "court" texts whose link is not from the courts.
- The notification of a text disappears only after the text is really removed.
- Activity no longer shows login codes, bank texts or texts from contacts. The old list is cleared once.
- Quick loans, betting and more hidden forms of the unsubscribe code are found.
- "Never remove texts from …" also works for sender names. "Clean up" keeps your choices when the phone is turned.
- Better contrast, larger buttons and screen reader support.

## 1.5

- An unsubscribe link counts as an unsubscribe code ("لغو 11l.eu/s").
- Smart detection knows more offers ("برنده شمش طلا", "بدون کارمزد", "جمعه سیاه", "از دست نده", "کف خرید") and link shorteners (zbl.io, i.snpf.ir and other very short links). A word such as "قبض" no longer protects an offer that comes with a link shortener.

## 1.4

After a full independent review of the app:

- Real texts are no longer removed because of the word «لغو» or «انصراف» followed by a number that is not a code ("هزینه لغو: 15,000 تومان", "جلسه لغو، به 15 آذر", "در صورت انصراف ۱۰ درصد", a bank's reversal). The code must now stand at the end of a line or before "را ارسال کنید". Codes written as "ارسال 11 جهت لغو" or "11 لغو" are found too.
- Smart detection no longer removes receipts and notices that mention a discount, a gift or a loan together with a link (orders, rides, bills, top-ups, loan instalments): texts with "ثبت شد", "رسید", "پیگیری", "قبض", "سررسید" … are never treated as advertising by their wording. Texts from unsaved personal numbers need a click-tracking link, or several offer words and emojis. Words are matched as words ("وام" is not found in "اقوام").
- More login codes ("کد: 48213", "Code 48213", "کد پیگیری"), bank texts ("مانده حساب: …", "واریزی:+…", "مبلغ: … ریال") and court notices (ثنا, ابلاغیه) are recognised and kept, also from advertising lines.
- Your Block and Allow words match at the start of a word only, and sender names match without regard to spaces ("Bank Mellat" = "BankMellat").
- A text is copied into "Removed texts" before it is removed; if the copy cannot be written, the text is not removed.
- A text is removed only if it is still the same text: a list in "Clean up" can be minutes old, and the phone may give the number of a removed text to a new one.
- A long "Clean up" no longer holds up incoming texts, and is shown on the Activity screen.
- Restore: a double tap no longer puts a text back twice; if Android refuses, nothing else is changed.
- Your Block words: a number is found after a word too ("11" in "لغو11"), not inside a longer number.
- Updates: the downloaded file must be signed by the same key as the installed app, or it is not installed. Hush never asks you to uninstall it.
- Smaller fixes: background checks no longer cancel each other; a crash in the notification listener cannot stop the app; "Clean up" searches again after SMS access is given.

## 1.3

- Unsubscribe codes hidden with invisible characters are now found. Some bulk senders put direction marks, no-break spaces or special letter forms into "لغو۱۱"; the phone shows the same text, but Hush did not recognise it.
- New: Smart detection (on by default). Advertising without an unsubscribe code, as operators (HAMRAH AVAL, Irancell) and many shops send it, is recognised by its wording: offer words (تخفیف، قسط، هدیه، جایزه، رایگان …) together with a link or emojis. Texts from contacts, login codes and bank texts are still kept, and a text from a personal mobile number also needs a link or several emojis. It can be switched off in Settings.

## 1.2

- Finds texts that a bulk line delivers long after sending them (the phone dates them by the sending time, so they were not found among the latest texts).
- If an advertising text is not in the message store at once, Hush checks again after 30 seconds, 2 minutes and 10 minutes.
- A check every 15 minutes, and one each time Hush is opened, removes anything left over.
- New Activity screen: what Hush did with each text, and why.

## 1.1

- Your Block words now always win: a text with a blocked word is removed even if it looks like a bank text or login code.
- Advertising that says "۳ روز مانده" or "تا پایان موجودی" is no longer mistaken for a bank text.
- A login code is only recognised when the text also has the code's digits.
- More ways of writing the unsubscribe code are recognised ("لغو ارسال: ۱۱", "لغو پیامک تبلیغاتی ۱۱ را ارسال کنید", "لغو/11" …).

## 1.0

- Removes advertising texts as soon as they arrive, while Google Messages stays your messaging app.
- Finds advertising by the unsubscribe code (لغو۱۱), advertising lines (1000, 2000, 3000, 5000) and your own lists.
- Login codes, bank texts and texts from contacts are kept.
- Clean up old texts in one go, after checking the list.
- Removed texts are kept for 7 days and can be restored.
- Optional: hide the notification of a removed text, and play the sound only for real texts.
- Checks GitHub for new versions when opened.
