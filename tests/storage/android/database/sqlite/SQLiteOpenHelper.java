package android.database.sqlite;

import android.content.Context;

public abstract class SQLiteOpenHelper {
    private final SQLiteDatabase db = new SQLiteDatabase();
    public SQLiteOpenHelper(Context context,String name,Object factory,int version) { onCreate(db); }
    public abstract void onCreate(SQLiteDatabase db);
    public abstract void onUpgrade(SQLiteDatabase db,int before,int after);
    public SQLiteDatabase getReadableDatabase() { return db; }
    public SQLiteDatabase getWritableDatabase() { return db; }
}
