package pk.cinejoy.app;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import static org.junit.Assert.*;

/** Executes JNI against the real host build, never a Java mock of the Rust implementation. */
public class RustCoreTest {
 @Test public void nativeVersionAndNullBoundaryWork(){
  assertTrue(RustCore.info().contains("3.0.0 · API 1"));
  assertFalse(NavigationPolicy.trusted(null));assertNull(NavigationPolicy.path(null));
  assertEquals("CineJoy-download",DownloadPolicy.filename(null));
 }
 @Test public void unicodeAndBinaryBuffersCrossJniIntact()throws Exception{
  String unicode="映画 🎬 فيلم";assertEquals(unicode+".mkv",DownloadPolicy.filename(unicode+".mkv"));
  assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",AssetRules.hash("abc".getBytes(StandardCharsets.UTF_8)));
  byte[] binary=new byte[65537];for(int i=0;i<binary.length;i++)binary[i]=(byte)(i*37);
  java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");StringBuilder expected=new StringBuilder();for(byte b:digest.digest(binary))expected.append(String.format("%02x",b&255));
  assertEquals(expected.toString(),AssetRules.hash(binary));
 }
 @Test public void invalidOperationAndServerErrorReachJavaAsHandledExceptions(){
  try{RustCore.call("bad-operation");fail();}catch(IllegalArgumentException expected){assertFalse(expected.getMessage().isEmpty());}
  try{AssetRules.validate("/_app/a.js","<!doctype html><title>503</title>".getBytes(StandardCharsets.UTF_8),"text/html");fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("HTML"));}
 }
 @Test public void largeDownloadProgressSurvivesJni(){
  assertEquals(50,DownloadPolicy.percent(4_500_000_000L,9_000_000_000L));
  assertEquals(100,DownloadPolicy.percent(Long.MAX_VALUE,Long.MAX_VALUE));
 }
 @Test public void migratedAssetAndAuthRulesAreUsedByAndroid(){
  assertFalse(AssetRules.allowed("/_app/%2e%2e/a.js"));
  assertEquals("AUTH",RustCore.call("popup.decide",AuthPolicyTest.START,"true"));
  assertNull(AuthPolicy.pageLink("https://cinejoy.pk/connect%2Ftrakt?code=secret"));
  assertFalse(LogSanitizer.clean("code=private state=secret").contains("private"));
 }
}
