package android.content;

import java.util.*;

public class SharedPreferences {
    private final Map<String,Object> values = new HashMap<>();
    public SharedPreferences edit() { return this; }
    public void apply() {}
    public boolean commit() { return true; }
    public boolean contains(String k) { return values.containsKey(k); }
    public SharedPreferences remove(String k) { values.remove(k); return this; }
    public SharedPreferences putLong(String k,long v) { values.put(k,v); return this; }
    public SharedPreferences putBoolean(String k,boolean v) { values.put(k,v); return this; }
    public SharedPreferences putString(String k,String v) { values.put(k,v); return this; }
    public boolean getBoolean(String k,boolean v) { return (boolean)values.getOrDefault(k,v); }
    public long getLong(String k,long v) { return (long)values.getOrDefault(k,v); }
    public String getString(String k,String v) { return (String)values.getOrDefault(k,v); }
    public Set<String> getStringSet(String k,Set<String> v) { return v; }
}
