package android.net;

public class Uri {
    public final String id;
    public String getLastPathSegment(){return id;}
    public Uri(String value) { id = value; }
    public static Uri withAppendedPath(Uri base,String id) { return new Uri(id); }
    public static String encode(String v) { return v; }
}
