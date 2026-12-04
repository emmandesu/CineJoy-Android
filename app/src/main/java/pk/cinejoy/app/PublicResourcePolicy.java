package pk.cinejoy.app;
import java.util.Map;
/** Rust supplies the narrow public-resource allowlist. Android supplies request Origin headers. */
final class PublicResourcePolicy {
 static String mime(String value){return RustCore.call("resource.mime",value);}
 static String origin(Map<String,String> headers){for(Map.Entry<String,String> e:headers.entrySet())if("Origin".equalsIgnoreCase(e.getKey()))return "https://cinejoy.pk".equals(e.getValue())||"https://www.cinejoy.pk".equals(e.getValue())?e.getValue():null;return null;}
}
