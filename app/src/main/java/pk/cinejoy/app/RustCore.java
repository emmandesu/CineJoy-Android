package pk.cinejoy.app;

/** The single JNI boundary. Android owns UI/lifecycle; the application core is Rust. */
public final class RustCore {
    static {
        String hostLibrary = System.getProperty("cinejoy.rust.library");
        if (hostLibrary == null || hostLibrary.isEmpty()) System.loadLibrary("cinejoy_core");
        else {
            // Robolectric uses isolated classloaders; give each one its own real native library.
            try {
                java.io.File copy=java.io.File.createTempFile("cinejoy-rust-test-",System.mapLibraryName("cinejoy_core"));
                java.nio.file.Files.copy(java.nio.file.Paths.get(hostLibrary),copy.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                copy.deleteOnExit();System.load(copy.getAbsolutePath());
            } catch(java.io.IOException e){throw new UnsatisfiedLinkError("Cannot load host Rust core: "+e.getClass().getSimpleName());}
        }
        String info = nativeCall("info", new String[0]);
        if (info == null || !info.contains("3.0.0 · API 1")) throw new UnsatisfiedLinkError("Incompatible CineJoy Rust core");
    }
    private RustCore() {}
    private static native String nativeCall(String operation, String[] args);
    private static native String nativeBytes(String operation, String path, String mime, byte[] data);
    static String call(String operation, String... args) { return nativeCall(operation,args); }
    static boolean bool(String operation,String... args) { return "true".equals(call(operation,args)); }
    static String bytes(String operation,String path,String mime,byte[] data) { return nativeBytes(operation,path,mime,data); }
    static String[] lines(String operation,String... args) { String result=call(operation,args);return result==null||result.isEmpty()?new String[0]:result.split("\n"); }
    public static String info() { return call("info"); }
}
