package android.content;

import android.app.AppOpsManager;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String APP_OPS_SERVICE = "appops";
    private final SharedPreferences prefs = new SharedPreferences();
    public final SQLiteDatabase inbox = new SQLiteDatabase();
    public boolean read = true, unavailable, refuse;
    public Runnable beforeDelete = () -> {};
    public Context() {
        inbox.execSQL("CREATE TABLE sms (_id INTEGER PRIMARY KEY AUTOINCREMENT, address TEXT, body TEXT, date INTEGER,"
                +"date_sent INTEGER, sub_id INTEGER, read INTEGER, seen INTEGER, type INTEGER)");
    }
    public final java.io.ByteArrayOutputStream settings=new java.io.ByteArrayOutputStream();
    public java.io.OutputStream openOutputStream(Uri uri,String mode){settings.reset();return settings;}
    public java.io.InputStream openInputStream(Uri uri){return new java.io.ByteArrayInputStream(settings.toByteArray());}
    public Context getApplicationContext() { return this; }
    public Context getContentResolver() { return this; }
    public Context getResources() { return this; }
    public String getString(int id,Object... a) { return ""; }
    public String getQuantityString(int id,int n,Object... a) { return ""; }
    public String getPackageName() { return "hush"; }
    public PackageManager getPackageManager() { return null; }
    public Object getSystemService(String key) { return new AppOpsManager(); }
    public int checkSelfPermission(String perm) { return read && !perm.endsWith("CONTACTS") ? 0 : -1; }
    public SharedPreferences getSharedPreferences(String name,int mode) { return prefs; }
    public Cursor query(Uri uri,String[] cols,String where,String[] args,String order) {
        if (unavailable) return null;
        if (uri.id != null) {
            beforeDelete.run();
            where = "_id="+uri.id+(where == null ? "" : " AND ("+where+")");
        }
        return inbox.query("sms",cols,where,args,null,null,order,null);
    }
    public int delete(Uri uri,String where,String[] args) {
        return inbox.delete("sms","_id="+uri.id,null);
    }
    public Uri insert(Uri uri,ContentValues v) {
        if (refuse) return null;
        return new Uri(""+inbox.insert("sms",null,v));
    }
}
