package pk.cinejoy.app;
/** Filename, MIME and overflow-safe multi-GB progress rules supplied by Rust. */
public final class DownloadPolicy {
 private DownloadPolicy(){}
 public static boolean fileResponse(String mime,String disposition,String path){return RustCore.bool("download.file",mime,disposition,path);}
 public static String filename(String input){return RustCore.call("download.name",input);}
 public static int percent(long downloaded,long total){return Integer.parseInt(RustCore.call("download.percent",Long.toString(downloaded),Long.toString(total)));}
}
