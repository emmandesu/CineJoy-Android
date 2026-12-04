package pk.cinejoy.app;
import java.io.*;
import java.util.*;
/** Android stream adapter. Rust owns dependency parsing, path validation, content validation and hashing. */
final class AssetRules {
 static final String BASE="https://cinejoy.pk";
 static final int MAX_FILES=450,MAX_FILE=12*1024*1024;
 static final long MAX_TOTAL=80L*1024*1024;
 static boolean allowed(String path){return RustCore.bool("asset.allowed",path);}
    // Vite's ratings glob uses source paths as keys for SVGs embedded inside the chunk.
    private static final java.util.regex.Pattern INLINE_RATING_KEY = java.util.regex.Pattern.compile(
            "[\"']\\.\\./assets/ratings/[a-z0-9-]+\\.svg[\"'](?=\\s*:)");
    static Set<String> references(String text, String from, boolean css) {
        String source = from.endsWith(".js") ? INLINE_RATING_KEY.matcher(text).replaceAll("\"\"") : text;
        return new TreeSet<>(Arrays.asList(RustCore.lines("asset.references", source, from, Boolean.toString(css))));
    }
 static String prepareHtml(String input)throws IOException{try{return RustCore.call("asset.html",input);}catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}}
 static void validate(String path,byte[] data,String mime)throws IOException{try{RustCore.bytes("asset.validate",path,mime,data);}catch(IllegalArgumentException e){throw new IOException(e.getMessage(),e);}}
 static String hash(byte[] data){return RustCore.bytes("asset.hash",null,null,data);}
 static byte[] read(InputStream in,int max)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Size limit exceeded");out.write(b,0,n);}return out.toByteArray();}
}
