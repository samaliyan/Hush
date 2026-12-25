package android.provider;

import android.net.Uri;

public class Telephony {
    public static class Sms {
        public static class Inbox { public static final Uri CONTENT_URI = new Uri(null); }
        public static final Uri CONTENT_URI = new Uri(null);
        public static final String _ID="_id", ADDRESS="address", BODY="body", DATE="date", DATE_SENT="date_sent",
                SUBSCRIPTION_ID="sub_id", READ="read", SEEN="seen", TYPE="type";
        public static final int MESSAGE_TYPE_INBOX = 1;
        public static String getDefaultSmsPackage(android.content.Context c) { return null; }
    }
}
