//! Bundled-site dependency parsing and validation. No server HTML can replace a valid JS/CSS file.
use crate::navigation;
use regex::Regex;
use sha2::{Digest, Sha256};
use std::{collections::BTreeSet, sync::LazyLock};
use url::Url;
pub const MAX_FILE: usize = 12 * 1024 * 1024;
static PATH: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^/[A-Za-z0-9_./@+-]+\.(?:js|css|json|woff2?|ttf|otf|svg|png|gif|webp|ico|wasm|bin)$")
        .unwrap()
});
static QUOTED: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r#"["']([^"'\s]+\.(?:js|css|json|woff2?|ttf|otf|svg|png|gif|webp|ico|wasm|bin)(?:\?[^"'\s]*)?)["']"#).unwrap()
});
static CSS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"url\(\s*["']?([^\)"']+)"#).unwrap());
static WORKER: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"serviceWorker\s*\.\s*register\s*\(").unwrap());
pub fn allowed(path: &str) -> bool {
    if !PATH.is_match(path)
        || path.starts_with("//")
        || path.split('/').any(|s| matches!(s, "." | ".."))
        || matches!(path, "/service-worker.js" | "/sw.js")
    {
        return false;
    }
    if path.ends_with(".bin") {
        return path.starts_with("/_app/immutable/assets/");
    }
    !path[1..].contains('/')
        || [
            "/_app/",
            "/assets/",
            "/brand/",
            "/img/",
            "/fonts/",
            "/hls/",
            "/icon-backup/",
        ]
        .iter()
        .any(|p| path.starts_with(p))
}
pub fn references(text: &str, from: &str, css: bool) -> BTreeSet<String> {
    let mut out = BTreeSet::new();
    let Ok(base) = Url::parse(&format!("https://cinejoy.pk{from}")) else {
        return out;
    };
    let mut add = |value: &str| {
        let v = value.trim();
        if v.starts_with("data:") || v.starts_with('#') || v.starts_with("%23") {
            return;
        }
        if !v.starts_with('/')
            && !v.starts_with('.')
            && !v.starts_with("https://")
            && !from.ends_with(".css")
        {
            return;
        }
        if let Ok(u) = base.join(v) {
            if !navigation::https(u.as_str()) || u.host_str() != Some("cinejoy.pk") {
                return;
            }
            // Reject encoded paths instead of decoding them into an unexpected on-disk location.
            if allowed(u.path()) {
                out.insert(u.path().into());
            }
        }
    };
    for c in QUOTED.captures_iter(text) {
        add(&c[1]);
    }
    if css {
        for c in CSS.captures_iter(text) {
            add(&c[1]);
        }
    }
    out
}
pub fn prepare_html(input: &str) -> Result<String, String> {
    if input.len() > MAX_FILE
        || !input.to_ascii_lowercase().contains("</html>")
        || !input.contains("/_app/immutable/entry/")
    {
        return Err("Unsupported frontend or server error page".into());
    }
    let needle = "if ('serviceWorker' in navigator) {";
    let mut html = input.to_owned();
    if let Some(start) = input.find(needle) {
        let mut end = start + needle.len();
        let mut depth = 1;
        while end < input.len() && depth > 0 {
            match input.as_bytes()[end] {
                b'{' => depth += 1,
                b'}' => depth -= 1,
                _ => {}
            }
            end += 1;
        }
        if depth != 0 {
            return Err("Invalid worker bootstrap".into());
        }
        html = format!("{}{}", &input[..start], &input[end..]);
    }
    if WORKER.is_match(&html) {
        return Err("Website worker bootstrap changed".into());
    }
    if references(&html, "/index.html", false)
        .iter()
        .filter(|p| p.starts_with("/_app/immutable/entry/"))
        .count()
        < 2
    {
        return Err("Missing frontend entry modules".into());
    }
    Ok(html.replace("</head>","<script>if('serviceWorker' in navigator){navigator.serviceWorker.getRegistrations().then(rs=>rs.forEach(r=>r.unregister())).catch(()=>{});}</script></head>"))
}
pub fn validate(path: &str, data: &[u8], mime: &str) -> Result<(), String> {
    if data.is_empty() || data.len() > MAX_FILE {
        return Err(format!("Invalid asset size: {path}"));
    }
    let head = String::from_utf8_lossy(&data[..data.len().min(512)])
        .trim()
        .to_ascii_lowercase();
    let mime = mime.to_ascii_lowercase();
    if mime.contains("text/html") || head.starts_with("<!doctype html") || head.starts_with("<html")
    {
        return Err(format!("Server returned HTML for {path}"));
    }
    if path.ends_with(".js")
        && !mime.is_empty()
        && !["javascript", "ecmascript", "octet-stream"]
            .iter()
            .any(|m| mime.contains(m))
    {
        return Err(format!("Wrong JavaScript content type: {path}"));
    }
    if path.ends_with(".css")
        && !mime.is_empty()
        && !mime.contains("text/css")
        && !mime.contains("octet-stream")
    {
        return Err(format!("Wrong CSS content type: {path}"));
    }
    Ok(())
}
pub fn hash(data: &[u8]) -> String {
    format!("{:x}", Sha256::digest(data))
}
