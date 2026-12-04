package android.content;
import java.io.*;import java.util.*;import android.content.res.AssetManager;
public class Context {
 public static final String CONNECTIVITY_SERVICE="connectivity";
 private final File root;private final AssetManager assets;private final Map<String,SharedPreferences> prefs=new HashMap<>();
 public Context(File root,File assets){this.root=root;this.assets=new AssetManager(assets);root.mkdirs();}
 public Context getApplicationContext(){return this;}
 public File getFilesDir(){return root;}
 public AssetManager getAssets(){return assets;}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs.computeIfAbsent(name,k->new SharedPreferences());}
 public Object getSystemService(String name){return new android.net.ConnectivityManager();}
}
