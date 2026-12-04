package android.content;
import java.util.*;
public class SharedPreferences {
 private final Map<String,Object> values=new HashMap<>();
 public synchronized String getString(String k,String d){return (String)values.getOrDefault(k,d);}
 public synchronized boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}
 public synchronized long getLong(String k,long d){return (Long)values.getOrDefault(k,d);}
 public Editor edit(){return new Editor();}
 public class Editor {
  final Map<String,Object> changes=new HashMap<>();
  public Editor putString(String k,String v){changes.put(k,v);return this;}
  public Editor putBoolean(String k,boolean v){changes.put(k,v);return this;}
  public Editor putLong(String k,long v){changes.put(k,v);return this;}
  public Editor remove(String k){changes.put(k,null);return this;}
  public boolean commit(){synchronized(SharedPreferences.this){changes.forEach((k,v)->{if(v==null)values.remove(k);else values.put(k,v);});}return true;}
  public void apply(){commit();}
 }
}
