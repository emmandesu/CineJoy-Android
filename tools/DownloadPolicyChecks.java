package pk.cinejoy.app;
public final class DownloadPolicyChecks {
 public static void main(String[] args){
  check(!DownloadPolicy.fileResponse("text/html", "attachment", "/movie.mp4"));
  check(DownloadPolicy.fileResponse("video/mp4",null,"/file"));
  check(DownloadPolicy.fileResponse("application/octet-stream",null,"/token"));
  check(!DownloadPolicy.fileResponse("application/json",null,"/file.mkv"));
  check(DownloadPolicy.percent(4_500_000_000L,9_000_000_000L)==50);
  check(DownloadPolicy.percent(1,-1)==-1);
  check(DownloadPolicy.percent(Long.MAX_VALUE,Long.MAX_VALUE)==100);
  check(!DownloadPolicy.filename("../../a/b\\evil\n.mkv").contains("/"));
  check(DownloadPolicy.filename(new String(new char[190]).replace('\0','x')+".mkv").length()<=150);
  System.out.println("PASS: file/HTML classification, safe names, multi-GB progress and unknown totals");
 }
 private static void check(boolean condition){if(!condition)throw new AssertionError();}
}
