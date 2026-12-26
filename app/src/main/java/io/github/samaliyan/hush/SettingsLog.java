package io.github.samaliyan.hush;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import java.util.*;

final class SettingsLog {
    private static boolean included(String k){
        return Arrays.asList("plans","allow_numbers","block_numbers","allow_words","block_words","review_words",
            "protected_sims","learning","split_learning","repeat_only","ad_lines","smart","review_at","remove_at",
            "sensitivity","delay","retention_days","review_alert").contains(k)||k.startsWith("category_")
            ||k.startsWith("off_")||k.startsWith("hold_")||k.startsWith("muted_");
    }
    static String snapshot(Context c){
        Map<String,Object> values=new HashMap<>();
        for(Map.Entry<String,?> entry:new Prefs(c).p.getAll().entrySet())
            if(included(entry.getKey()))values.put(entry.getKey(),entry.getValue());
        return new JSONObject(values).toString();
    }
    static void save(Context c,String label){
        SQLiteDatabase db=Vault.get(c).getWritableDatabase();
        db.execSQL("INSERT INTO journal(name,at,settings) VALUES(?,?,?)",
            new Object[]{label,System.currentTimeMillis(),snapshot(c)});
        db.execSQL("DELETE FROM journal WHERE id IN (SELECT id FROM journal ORDER BY id DESC LIMIT -1 OFFSET 40)");
    }
    static void apply(Context c,String data){
        try{
            JSONObject values=new JSONObject(data);
            save(c,"Undo");
            SharedPreferences p=new Prefs(c).p;
            SharedPreferences.Editor edit=p.edit();
            for(String key:p.getAll().keySet())if(included(key))edit.remove(key);
            Iterator<String> keys=values.keys();
            while(keys.hasNext()){
                String key=keys.next();if(!included(key))continue;
                Object v=values.get(key);
                if(v instanceof Boolean)edit.putBoolean(key,(Boolean)v);
                else if(v instanceof Number)edit.putLong(key,((Number)v).longValue());
                else edit.putString(key,v.toString());
            }
            Cleaner.startFromNow(c);edit.apply();
        }catch(org.json.JSONException e){throw new IllegalArgumentException(e);}
    }
}
