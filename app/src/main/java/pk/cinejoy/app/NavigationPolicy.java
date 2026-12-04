package pk.cinejoy.app;
/** Android-facing adapter for the Rust URL boundary. */
public final class NavigationPolicy {
 private NavigationPolicy() {}
 public static boolean https(String s){return RustCore.bool("nav.https",s);}
 public static boolean trusted(String s){return RustCore.bool("nav.trusted",s);}
 public static String path(String s){return RustCore.call("nav.path",s);}
 public static boolean page(String s){return RustCore.bool("nav.page",s);}
 public static boolean watch(String s){return RustCore.bool("nav.watch",s);}
}
