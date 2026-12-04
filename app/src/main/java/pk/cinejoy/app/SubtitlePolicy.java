package pk.cinejoy.app;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Only subtitle providers observed in CineJoy's player; this is not a general URL proxy. */
final class SubtitlePolicy {
    static final int MAX_BYTES=2*1024*1024;
    private static final Set<String> HOSTS=new HashSet<>(Arrays.asList("subs.wing.st","nebula.bright67.online","vidapi.cloud"));
    static boolean allowed(String value){
        try {URI u=new URI(value);return value.length()<=8192&&"https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT))&&u.getRawUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)&&u.getRawFragment()==null;}
        catch(Exception e){return false;}
    }
    static String vtt(byte[] data)throws IOException{
        if(data.length==0||data.length>MAX_BYTES)throw new IOException("Subtitle file is empty or too large");
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();}
        catch(CharacterCodingException e){throw new IOException("Subtitle text is not UTF-8");}
        text=text.replaceFirst("^\uFEFF","").replace("\r\n","\n").replace('\r','\n');
        if(text.indexOf('\0')>=0)throw new IOException("Invalid subtitle text");
        if(text.matches("(?s)^WEBVTT(?:[ \\t][^\\n]*)?(?:\\n.*)?$"))return text;
        // SRT is common on the same providers; only convert actual cue timings.
        if(text.matches("(?s)^\\s*(?:\\d+\\n)?\\d{2}:\\d{2}:\\d{2},\\d{3} --> \\d{2}:\\d{2}:\\d{2},\\d{3}[^\\n]*\\n.*"))
            return "WEBVTT\n\n"+text.replaceAll("(?m)^(\\d{2}:\\d{2}:\\d{2}),(\\d{3})( --> \\d{2}:\\d{2}:\\d{2}),(\\d{3})", "$1.$2$3.$4");
        throw new IOException("Provider returned no WebVTT or SRT subtitles");
    }
}
