package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import java.sql.*;

public class SQLiteDatabase {
    private boolean success;
    private boolean active;
    public boolean inTransaction(){return active;}
    public void beginTransaction() { active=true;success=false; execSQL("BEGIN"); }
    public void setTransactionSuccessful() { success=true; }
    public void endTransaction() { active=false;execSQL(success ? "COMMIT" : "ROLLBACK"); }
    private final Connection db;
    public SQLiteDatabase() {
        try { db = DriverManager.getConnection("jdbc:sqlite::memory:"); }
        catch (SQLException e) { throw new RuntimeException(e); }
    }
    private PreparedStatement prepare(String sql, Object[] args) throws SQLException {
        PreparedStatement p = db.prepareStatement(sql);
        if (args != null) for (int i=0; i<args.length; i++) p.setObject(i+1,args[i]);
        return p;
    }
    public int execSQL(String sql, Object... args) {
        try (PreparedStatement p = prepare(sql,args)) { return p.executeUpdate(); }
        catch (SQLException e) { throw new RuntimeException(sql,e); }
    }
    public Cursor rawQuery(String sql, String[] args) {
        try (PreparedStatement p = prepare(sql,args); ResultSet rs = p.executeQuery()) { return new Cursor(rs); }
        catch (SQLException e) { throw new RuntimeException(sql,e); }
    }
    public Cursor query(String table,String[] cols,String where,String[] args,String group,String having,String order,String limit) {
        return rawQuery("SELECT "+String.join(",",cols)+" FROM "+table+(where==null?"":" WHERE "+where)
                +(order==null?"":" ORDER BY "+order)+(limit==null?"":" LIMIT "+limit),args);
    }
    public long insertOrThrow(String table,String unused,ContentValues v) {
        return insert(table,unused,v);
    }
    public long insert(String table,String unused,ContentValues v) {
        execSQL("INSERT INTO "+table+"("+String.join(",",v.keySet())+") VALUES(?"+",?".repeat(v.size()-1)+")",v.values().toArray());
        Cursor c = rawQuery("SELECT last_insert_rowid()",null);
        c.moveToFirst();
        return c.getLong(0);
    }
    public int delete(String table,String where,String[] args) {
        return execSQL("DELETE FROM "+table+(where==null?"":" WHERE "+where),(Object[])args);
    }
}
