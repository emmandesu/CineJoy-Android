package pk.cinejoy.app;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.*;
public final class AssetRulesChecks {
    static int checks;
    static void expect(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    interface Attempt{void run()throws Exception;}
    static void rejects(Attempt fn,String label)throws Exception{checks++;try{fn.run();}catch(IOException expected){return;}throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        for(String path:new String[]{"/../secret.js","/_app/%2e%2e/x.js","//evil.test/a.js","/api/user.json","/watch/movie/a.mp4","/_app/a.js?auth=key","/service-worker.js","/sw.js","/data/blob.exe","/img/a\\b.svg"})expect(!AssetRules.allowed(path),"unsafe path "+path);
        for(String path:new String[]{"/_app/immutable/entry/app.123.js","/brand/wordmark.svg","/hls/player.wasm","/pwa-512.png"})expect(AssetRules.allowed(path),"static path "+path);
        String html=Files.readString(Path.of(args[0])),sw=Files.readString(Path.of(args[1]));
        String ready=AssetRules.prepareHtml(html);expect(!ready.contains("serviceWorker.register("),"worker removed");expect(ready.contains("kit.start(app, element)"),"application bootstrap kept");expect(ready.contains("getRegistrations"),"old worker cleanup");
        Set<String> paths=AssetRules.references(sw,"/service-worker.js",false);expect(paths.size()>150,"real upstream asset manifest");
        Set<String> bootstrap=AssetRules.references(ready,"/index.html",false);
        expect(bootstrap.stream().anyMatch(path->path.startsWith("/_app/immutable/entry/app.")&&paths.contains(path)),
                "HTML and service worker reference the same app entry");
        Set<String> css=AssetRules.references("x{src:url('../fonts/a.woff2')} y{background:url(data:image/svg+xml;base64,AA)} z{mask:url(%23a)}","/assets/main.css",true);expect(css.equals(new TreeSet<>(Arrays.asList("/fonts/a.woff2"))),"relative CSS & embedded references");
        Set<String> js=AssetRules.references("import '../chunks/a.js'; import('/_app/node.js');const x='https://evil.test/a.js';","/_app/entry/a.js",false);expect(js.contains("/_app/chunks/a.js")&&js.size()==2,"local module graph");
        rejects(()->AssetRules.prepareHtml("<!DOCTYPE html><html>Service unavailable</html>"),"503 HTML rejected");
        rejects(()->AssetRules.prepareHtml(html.replace("if ('serviceWorker' in navigator)","if (navigator.serviceWorker)")),"unknown worker bootstrap rejected");
        rejects(()->AssetRules.validate("/_app/a.js","<!doctype html><title>503</title>".getBytes(),"text/html"),"HTML masquerading as JS rejected");
        rejects(()->AssetRules.validate("/assets/a.css","wrong".getBytes(),"application/json"),"CSS wrong type rejected");
        rejects(()->AssetRules.read(new ByteArrayInputStream(new byte[10]),9),"oversized response rejected");
        expect(!AssetRules.hash("original".getBytes()).equals(AssetRules.hash("corrupt".getBytes())),"corruption detected");
        String cleaned=LogSanitizer.clean("Failed https://cinejoy.pk/_app/a.js?token=SECRET#frag and https://signed.test/path/SECRET?signature=OTHER token=HIDDEN email@example.com");
        expect(!cleaned.contains("SECRET")&&!cleaned.contains("HIDDEN")&&!cleaned.contains("OTHER")&&!cleaned.contains("email@example.com"),"log redaction");
        expect(cleaned.contains("/_app/a.js"),"CSS/JS paths remain useful");
        expect(LogSanitizer.clean(cleaned).equals(cleaned),"redaction idempotent");
        expect(LogSanitizer.clean("z".repeat(7000)).length()<=1800,"bounded messages");
        System.out.println("PASS: "+checks+" updater parser, server-error, dependency, size and log-redaction checks; "+paths.size()+" upstream static assets discovered");
    }
}
