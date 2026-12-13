use cinejoy_core::{
    assets, auth, diagnostics, dispatch, dns, downloads, navigation as nav, resources,
};
use hickory_proto::{
    op::{Message, MessageType, Query, ResponseCode},
    rr::{
        rdata::{A, AAAA, CNAME},
        Name, RData, Record, RecordType,
    },
};
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

const START: &str = "https://api.trakt.tv/oauth/authorize?response_type=code&client_id=fixture&redirect_uri=https%3A%2F%2Fcinejoy.pk%2Fconnect%2Ftrakt";
const RETURN: &str = "https://cinejoy.pk/connect/trakt";

#[test]
fn urls_preserve_original_boundary_before_normalization() {
    for u in [
        "https://cinejoy.pk/../settings",
        "https://cinejoy.pk/%2e%2e/settings",
        "https://cinejoy.pk/a/./b",
        "https://cinejoy.pk/a%5cb",
        "https://cinejoy.pk/a%00b",
        "https://cinejoy.pk/a%0Ab",
    ] {
        assert!(nav::path(u).is_none(), "{u}");
    }
    assert_eq!(
        nav::path("https://CINEJOY.PK:443/search/hello%20world?q=x#y").as_deref(),
        Some("/search/hello world")
    );
    assert_eq!(nav::path("https://cinejoy.pk").as_deref(), Some("/"));
}
#[test]
fn urls_reject_other_origins_credentials_and_schemes() {
    for u in [
        "https://cinejoy.pk.evil.test/",
        "https://cinejoy.pk@evil.test/",
        "https://user@cinejoy.pk/",
        "https://cinejoy.pk:444/",
        "https://cinejoy.pk\\@evil.test/",
        "http://cinejoy.pk/",
        "javascript:alert(1)",
        "//cinejoy.pk/",
        "https://%63inejoy.pk/",
        " https://cinejoy.pk/",
        "https://cinejoy.pk/%zz",
    ] {
        assert!(!nav::trusted(u), "{u}");
    }
}
#[test]
fn bundled_routes_do_not_capture_apis_or_assets() {
    for p in [
        "/",
        "/settings/player",
        "/calendar",
        "/lists/hidden",
        "/studio/123",
        "/network/123",
        "/watch/tv/1/2/3",
        "/connect/trakt",
        "/movie/123",
        "/series/",
    ] {
        assert!(nav::page(p), "{p}");
    }
    for p in [
        "/api/catalogue",
        "/studio/1/__data.json",
        "/network/api",
        "/lists/hidden/other",
        "/debug/notifications",
        "/_app/version.json",
        "/movie/123/__data.json",
        "/watch/tv/123",
        "/unknown",
    ] {
        assert!(!nav::page(p), "{p}");
    }
}
#[test]
fn popup_gestures_do_not_authorize_ads() {
    for u in [
        "https://ads.example/click",
        "https://files.example/unsolicited.mp4",
        "intent://launch/#Intent;end",
        "blob:https://cinejoy.pk/id",
    ] {
        assert_eq!(nav::popup(u, false), "BLOCK");
    }
    assert_eq!(nav::popup("about:blank#tracking", false), "WAIT");
    assert_eq!(nav::popup("https://files.example/file", true), "DOWNLOAD");
    assert_eq!(nav::popup(START, true), "AUTH");
    assert_eq!(nav::popup(RETURN, true), "AUTH_RETURN");
    assert_eq!(
        nav::popup("https://cinejoy.pk/watch/movie/1", false),
        "IN_APP"
    );
}
#[test]
fn popup_diagnostics_contain_no_secret_payloads() {
    assert_eq!(
        nav::destination("https://user:password@ads.example/private?token=secret#code"),
        "scheme=https; host=ads.example"
    );
    assert_eq!(
        nav::destination("blob:https://cinejoy.pk/private-id"),
        "scheme=blob; host=cinejoy.pk"
    );
    assert_eq!(
        nav::destination("intent://launch/#Intent;token=secret;end"),
        "scheme=intent; host=launch"
    );
}
#[test]
fn oauth_provider_and_redirect_are_bound() {
    assert_eq!(auth::provider(START), Some("trakt"));
    for u in [
        START.replace("api.trakt.tv", "api.trakt.tv.evil.test"),
        START.replace("cinejoy.pk", "evil.test"),
        START.replace("%2Ftrakt", "%2Fsimkl"),
        format!("{START}&redirect_uri=https://evil.test"),
        format!("{START}#fragment"),
    ] {
        assert_eq!(auth::provider(&u), None);
    }
}
#[test]
fn oauth_state_is_unique_expiring_and_callback_fields_are_limited() {
    let u = format!("{RETURN}?code=abc&state=nonce&redirect=https://evil.test");
    assert_eq!(
        auth::callback(&u, RETURN, "nonce", 1000, 2000, "original").as_deref(),
        Some("https://cinejoy.pk/connect/trakt?code=abc&state=original")
    );
    assert!(auth::callback(&u, RETURN, "wrong", 1000, 2000, "").is_none());
    assert!(auth::callback(&u, RETURN, "nonce", 1000, 999, "").is_none());
    assert!(auth::callback(&u, RETURN, "nonce", 1000, 1001 + auth::TTL, "").is_none());
    assert!(auth::callback(&format!("{u}&state=nonce"), RETURN, "nonce", 1000, 2000, "").is_none());
    assert!(auth::callback(&format!("{u}&error=no"), RETURN, "nonce", 1000, 2000, "").is_none());
}
#[test]
fn links_cannot_bypass_callback_validation() {
    assert_eq!(
        nav::page_link("http://cinejoy.pk/movie/1").as_deref(),
        Some("https://cinejoy.pk/movie/1")
    );
    for u in [
        RETURN,
        "https://cinejoy.pk/connect%2Ftrakt?code=x",
        "https://cinejoy.pk/connect/%74rakt?code=x",
        "https://cinejoy.pk/a/../settings",
    ] {
        assert!(nav::page_link(u).is_none());
    }
    assert!(auth::shared_link("https://cinejoy.pk/movie/1 https://cinejoy.pk/movie/2").is_none());
}
#[test]
fn filenames_preserve_unicode_and_extensions_without_path_traversal() {
    let f = downloads::filename(&format!("{}🎬.mkv", "é🎥".repeat(100)));
    assert!(f.encode_utf16().count() <= 150);
    assert!(f.ends_with(".mkv"));
    assert!(!downloads::filename("../../evil\\file\0.mp4").contains('/'));
    assert_eq!(downloads::filename("..."), "CineJoy-download");
}
#[test]
fn download_classification_rejects_html_and_json_landing_pages() {
    assert!(!downloads::file_response(
        "text/html",
        "attachment",
        "/video.mp4"
    ));
    assert!(!downloads::file_response(
        "application/json",
        "",
        "/video.mkv"
    ));
    assert!(downloads::file_response("video/mp4", "", "/file"));
    assert!(!downloads::file_response("", "", "mp4"));
}
#[test]
fn progress_handles_extreme_sizes_without_overflow() {
    assert_eq!(downloads::percent(4_500_000_000, 9_000_000_000), 50);
    assert_eq!(downloads::percent(i64::MAX, i64::MAX), 100);
    assert_eq!(downloads::percent(i64::MIN, 1), 0);
    assert_eq!(downloads::percent(1, -1), -1);
}
#[test]
fn asset_paths_and_dependencies_stay_local() {
    assert!(assets::allowed("/img/welcome.gif"));
    assert!(assets::allowed("/_app/immutable/assets/model.123.bin"));
    assert!(!assets::allowed("/assets/download.bin"));
    for p in [
        "/../secret.js",
        "/_app/%2e%2e/x.js",
        "//evil.test/a.js",
        "/api/user.json",
        "/service-worker.js",
        "/sw.js",
        "/_app/a.js?token=secret",
    ] {
        assert!(!assets::allowed(p), "{p}");
    }
    let refs = assets::references(
        "import '../chunks/a.js'; import('/_app/node.js'); const x='https://evil.test/a.js';",
        "/_app/entry/a.js",
        false,
    );
    assert_eq!(
        refs.into_iter().collect::<Vec<_>>(),
        ["/_app/chunks/a.js", "/_app/node.js"]
    );
    assert_eq!(
        assets::references(
            "x{src:url('../fonts/a.woff2')} y{mask:url(%23a)}",
            "/assets/main.css",
            true
        )
        .len(),
        1
    );
}
#[test]
fn asset_validation_keeps_server_errors_out_of_updates() {
    assert!(assets::validate(
        "/_app/a.js",
        b"<!doctype html><title>503</title>",
        "text/html"
    )
    .is_err());
    assert!(assets::validate("/a.css", b"wrong", "application/json").is_err());
    assert!(assets::validate("/a.js", b"export{}", "text/javascript").is_ok());
    assert!(assets::prepare_html("<html>Service unavailable</html>").is_err());
    assert_eq!(
        assets::hash(b"abc"),
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    );
}
#[test]
fn actual_bundled_html_retains_bootstrap() {
    let html = include_str!("../../app/src/main/assets/site/index.html");
    let result = assets::prepare_html(html).unwrap();
    assert!(result.contains("kit.start(app, element)"));
    assert!(!result.contains("serviceWorker.register("));
    assert!(assets::references(&result, "/index.html", false).len() > 2);
}
#[test]
fn logs_redact_before_storage_and_remain_bounded() {
    let source="code=secret123 state=nonce token=hidden https://cinejoy.pk/_app/a.js?token=secret#frag https://signed.test/secret?signature=other email@example.com Bearer private-value";
    let clean = diagnostics::clean(source);
    for secret in [
        "secret123",
        "nonce",
        "hidden",
        "secret#",
        "/secret",
        "signature=other",
        "email@example.com",
        "private-value",
    ] {
        assert!(!clean.contains(secret), "{clean}");
    }
    assert!(clean.contains("/_app/a.js"));
    assert_eq!(diagnostics::clean(&clean), clean);
    assert!(
        diagnostics::clean(&"🎬".repeat(7000))
            .encode_utf16()
            .count()
            <= 1800
    );
}
#[test]
fn logs_remove_entire_sensitive_headers_and_quoted_values() {
    let source = concat!(
        "Authorization: Basic fixture-basic\n",
        "Cookie: first=fixture-cookie-a; second=fixture-cookie-b\n",
        "Proxy-Authorization: Bearer fixture-proxy\n",
        "password=\"fixture-password with spaces\""
    );
    let clean = diagnostics::clean(source);
    assert_eq!(
        clean,
        "Authorization: [redacted]\nCookie: [redacted]\nProxy-Authorization: [redacted]\npassword=[redacted]"
    );
    assert_eq!(diagnostics::clean(&clean), clean);
}

#[test]
fn dns_section_counts_must_fit_in_received_packet() {
    let mut header = [0; 12];
    header[5] = 1; // A root-name question still requires five bytes after the header.
    assert_eq!(
        dns::answers(&header, "cinejoy.pk", hickory_proto::rr::RecordType::A),
        Err("Invalid DNS section counts".into())
    );
}
#[test]
fn resource_allowlist_remains_narrow() {
    assert_eq!(
        resources::mime("https://flagsapi.com/PH/flat/64.png"),
        Some("image/png")
    );
    assert_eq!(
        resources::mime("https://api.introdb.app/intro?imdb_id=tt0903747&season=1&episode=1"),
        Some("application/json")
    );
    for u in [
        "https://api.introdb.app/submit",
        "https://flagsapi.com/PH/flat/64.png?secret=1",
        "https://api.introdb.app/intro?imdb_id=tt0903747&token=secret",
        "https://api.introdb.app/intro?imdb_id=tt0903747&imdb_id=tt1234567",
    ] {
        assert_eq!(resources::mime(u), None);
    }
}
#[test]
fn all_dns_modes_use_literal_public_bootstrap_addresses() {
    assert_eq!(dns::PROVIDERS.len(), 6);
    for p in &dns::PROVIDERS[1..] {
        assert!(p.endpoint.starts_with("https://"));
        for address in p.bootstrap {
            assert!(dns::public(address.parse().unwrap()));
        }
    }
    assert_eq!(dns::provider("unknown").mode, "system");
}
#[test]
fn dns_rejects_local_addresses_in_both_families() {
    for ip in [
        "0.0.0.0",
        "127.0.0.1",
        "10.0.0.1",
        "192.168.1.1",
        "169.254.1.1",
        "100.64.0.1",
        "198.18.0.1",
        "224.0.0.1",
        "::",
        "::1",
        "fc00::1",
        "fe80::1",
        "fec0::1",
        "ff00::1",
        "::ffff:127.0.0.1",
    ] {
        assert!(!dns::public(ip.parse().unwrap()), "{ip}");
    }
    assert!(dns::public("1.1.1.1".parse().unwrap()));
    assert!(dns::public("2606:4700:4700::1111".parse().unwrap()));
}
fn response(host: &str, kind: RecordType) -> Message {
    let mut m = Message::new();
    m.set_id(0)
        .set_message_type(MessageType::Response)
        .add_query(Query::query(Name::from_ascii(host).unwrap(), kind));
    m
}
#[test]
fn dns_packets_validate_question_and_follow_only_linked_cnames() {
    let mut m = response("cinejoy.pk", RecordType::A);
    m.add_answer(Record::from_rdata(
        Name::from_ascii("cinejoy.pk").unwrap(),
        60,
        RData::CNAME(CNAME(Name::from_ascii("cdn.example").unwrap())),
    ));
    m.add_answer(Record::from_rdata(
        Name::from_ascii("cdn.example").unwrap(),
        60,
        RData::A(A(Ipv4Addr::new(1, 1, 1, 1))),
    ));
    m.add_answer(Record::from_rdata(
        Name::from_ascii("unrelated.example").unwrap(),
        60,
        RData::A(A(Ipv4Addr::new(8, 8, 8, 8))),
    ));
    assert_eq!(
        dns::answers(&m.to_vec().unwrap(), "cinejoy.pk", RecordType::A).unwrap(),
        ["1.1.1.1".parse::<IpAddr>().unwrap()]
    );
    assert!(dns::answers(&m.to_vec().unwrap(), "evil.example", RecordType::A).is_err());
    assert!(dns::answers(&m.to_vec().unwrap(), "cinejoy.pk", RecordType::AAAA).is_err());
}
#[test]
fn dns_filter_results_fail_closed() {
    let mut m = response("ads.example", RecordType::A);
    m.set_response_code(ResponseCode::NXDomain);
    assert!(
        dns::answers(&m.to_vec().unwrap(), "ads.example", RecordType::A)
            .unwrap_err()
            .contains("NXDOMAIN")
    );
    m.set_response_code(ResponseCode::NoError)
        .add_answer(Record::from_rdata(
            Name::from_ascii("ads.example").unwrap(),
            60,
            RData::A(A(Ipv4Addr::UNSPECIFIED)),
        ));
    assert!(
        dns::answers(&m.to_vec().unwrap(), "ads.example", RecordType::A)
            .unwrap_err()
            .contains("filtered")
    );
    assert!(dns::answers(&[0; 8], "ads.example", RecordType::A).is_err());
}
#[test]
fn ipv6_answers_and_queries_roundtrip() {
    let packet = dns::packet("cinejoy.pk", RecordType::AAAA).unwrap();
    assert_eq!(
        Message::from_vec(&packet).unwrap().queries()[0].query_type(),
        RecordType::AAAA
    );
    let mut m = response("cinejoy.pk", RecordType::AAAA);
    let ip = "2606:4700:4700::1111".parse::<Ipv6Addr>().unwrap();
    m.add_answer(Record::from_rdata(
        Name::from_ascii("cinejoy.pk").unwrap(),
        60,
        RData::AAAA(AAAA(ip)),
    ));
    assert_eq!(
        dns::answers(&m.to_vec().unwrap(), "cinejoy.pk", RecordType::AAAA).unwrap(),
        [IpAddr::V6(ip)]
    );
}
#[test]
fn native_dispatch_checks_arguments_and_version() {
    assert!(dispatch("info", &[])
        .unwrap()
        .unwrap()
        .contains("3.0.0 · API 1"));
    assert!(dispatch("unknown", &[]).is_err());
    assert!(dispatch("download.percent", &[]).is_err());
    assert_eq!(
        dispatch("nav.trusted", &[None]).unwrap().as_deref(),
        Some("false")
    );
}
