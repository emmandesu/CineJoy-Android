package pk.cinejoy.app;
/** Redaction executes in Rust before any diagnostic message is written to disk. */
final class LogSanitizer {
 static String url(String value){return RustCore.call("log.url",value);}
 static String clean(String value){return RustCore.call("log.clean",value);}
}
