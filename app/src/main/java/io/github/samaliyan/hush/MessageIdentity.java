package io.github.samaliyan.hush;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class MessageIdentity {
    private MessageIdentity() {}

    static String fingerprint(String sender, String body) {
        String s = sender == null ? "" : sender;
        String value = s.length() + ":" + s + (body == null ? "" : body);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte b : hash) {
                result.append(Character.forDigit((b >>> 4) & 15, 16));
                result.append(Character.forDigit(b & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static boolean sameSender(String expected, String actual) {
        if (expected == null || actual == null) return false;
        String number = Rules.normalizeNumber(expected);
        if (!number.isEmpty()) return number.equals(Rules.normalizeNumber(actual));
        String name = Rules.nameKey(expected);
        return !name.isEmpty() && name.equals(Rules.nameKey(actual));
    }

    // Android 15 may replace the whole notification with a system placeholder.
    // Never use this path for visible message contents or a different numeric sender.
    static boolean hiddenCandidate(String sender, long date, String title, String text, long when) {
        if (date <= 0 || date != when || text == null) return false;
        if (!text.equalsIgnoreCase("Sensitive notification content hidden")
                && !text.equals("محتوای اعلان حساس پنهان شده است")
                && !text.equalsIgnoreCase("Sensitive content hidden")) return false;
        return title == null || Rules.normalizeNumber(title).isEmpty() || sameSender(sender, title);
    }

    static boolean matches(String sender, String body, long date, String title, String text, long when) {
        if (!sameSender(sender, title) || date <= 0 || date != when) return false;
        if (text == null || text.isEmpty()) return true;
        String a = Rules.normalizeText(body), b = Rules.normalizeText(text);
        if (b.length() < 4) return false;
        if (a.equals(b)) return true;
        if (!b.endsWith("...")) return false;
        String prefix = b.substring(0, b.length() - 3).trim();
        return prefix.length() >= 12 && a.startsWith(prefix);
    }
}
