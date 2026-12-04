package pk.cinejoy.app;
/** A Play tap is not consent to launch an external app. All decisions are made in Rust. */
final class PopupPolicy {
 enum Action { WAIT, AUTH, AUTH_RETURN, DOWNLOAD, IN_APP, BLOCK }
 static Action decide(String url,boolean download){return Action.valueOf(RustCore.call("popup.decide",url,Boolean.toString(download)));}
 static String destination(String url){return RustCore.call("popup.destination",url);}
}
