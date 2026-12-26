package android.database;

import java.sql.*;
import java.util.*;

public class Cursor implements AutoCloseable {
    private final List<Object[]> rows = new ArrayList<>();
    private int pos = -1;
    public Cursor(ResultSet rs) throws SQLException {
        int count = rs.getMetaData().getColumnCount();
        while (rs.next()) {
            Object[] row = new Object[count];
            for (int i=0; i<count; i++) row[i] = rs.getObject(i+1);
            rows.add(row);
        }
    }
    public boolean moveToFirst() { pos=0; return !rows.isEmpty(); }
    public boolean moveToNext() { return ++pos < rows.size(); }
    public boolean isNull(int i) { return rows.get(pos)[i] == null; }
    public long getLong(int i) { return isNull(i) ? 0 : ((Number)rows.get(pos)[i]).longValue(); }
    public int getInt(int i) { return (int)getLong(i); }
    public String getString(int i) { return isNull(i)?null:String.valueOf(rows.get(pos)[i]); }
    public void close() {}
}
