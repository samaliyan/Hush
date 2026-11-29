# Changelog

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
