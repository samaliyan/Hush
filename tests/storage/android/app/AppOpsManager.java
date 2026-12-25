package android.app;

public class AppOpsManager {
    public static final int MODE_ALLOWED = 0;
    public int unsafeCheckOpNoThrow(String key,int uid,String pkg) { return 0; }
    public int checkOpNoThrow(String key,int uid,String pkg) { return 0; }
}
