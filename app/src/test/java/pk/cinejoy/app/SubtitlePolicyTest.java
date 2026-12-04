package pk.cinejoy.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import static org.junit.Assert.*;
public class SubtitlePolicyTest {
 @Test public void allowsOnlyKnownHttpsSubtitleProviders(){
  for(String host:new String[]{"subs.wing.st","nebula.bright67.online","vidapi.cloud"})assertTrue(SubtitlePolicy.allowed("https://"+host+"/subtitle.vtt?token=sample"));
  for(String url:new String[]{"http://subs.wing.st/a","https://subs.wing.st.evil/a","https://user@subs.wing.st/a","https://subs.wing.st:8080/a","https://127.0.0.1/a","file:///tmp/a","https://cinejoy.pk/","https://subs.wing.st/a#fragment"})assertFalse(url,SubtitlePolicy.allowed(url));
 }
 @Test public void normalizesVttAndConvertsSrtCueTimingsOnly()throws Exception{
  assertEquals("WEBVTT\n\n",SubtitlePolicy.vtt("\uFEFFWEBVTT\r\n\r\n".getBytes(StandardCharsets.UTF_8)));
  String s="1\n00:00:01,000 --> 00:00:02,500\nHello, world\n";
  assertEquals("WEBVTT\n\n1\n00:00:01.000 --> 00:00:02.500\nHello, world\n",SubtitlePolicy.vtt(s.getBytes(StandardCharsets.UTF_8)));
 }
 @Test public void rejectsHtmlJsonBinaryEmptyAndOversizedBodies(){
  for(byte[] body:new byte[][]{"<html>502 Bad Gateway</html>".getBytes(),"{\"error\":true}".getBytes(),new byte[]{(byte)0xff},new byte[0],new byte[SubtitlePolicy.MAX_BYTES+1],"WEBVTTBAD\n\n".getBytes(),"WEBVTT\n\0".getBytes()}){
   try{SubtitlePolicy.vtt(body);fail("Must reject invalid text");}catch(IOException expected){}
  }
 }
}
