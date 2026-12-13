//! URL policy. Validate the original spelling before a browser-style parser can normalize it.
use percent_encoding::percent_decode_str;
use regex::Regex;
use std::sync::LazyLock;
use url::Url;

pub fn parse(value: &str) -> Option<Url> {
    if value.len() > 16384
        || value
            .chars()
            .any(|c| c.is_control() || c.is_whitespace() || c == '\\')
    {
        return None;
    }
    let bytes = value.as_bytes();
    for (i, b) in bytes.iter().enumerate() {
        if *b == b'%'
            && (i + 2 >= bytes.len()
                || !bytes[i + 1].is_ascii_hexdigit()
                || !bytes[i + 2].is_ascii_hexdigit())
        {
            return None;
        }
    }
    Url::parse(value).ok()
}

pub fn https(value: &str) -> bool {
    let Some(url) = parse(value) else {
        return false;
    };
    let Some((scheme, tail)) = value.split_once("://") else {
        return false;
    };
    let authority = tail.split(['/', '?', '#']).next().unwrap_or("");
    scheme.eq_ignore_ascii_case("https")
        && !authority.is_empty()
        && !authority.contains('@')
        && !authority.contains('%')
        && url.scheme() == "https"
        && url.host_str().is_some()
        && url.port_or_known_default() == Some(443)
        && url.username().is_empty()
        && url.password().is_none()
}

pub fn trusted(value: &str) -> bool {
    https(value)
        && parse(value)
            .is_some_and(|u| matches!(u.host_str(), Some("cinejoy.pk" | "www.cinejoy.pk")))
}

pub fn raw_path(value: &str) -> Option<&str> {
    let (_, tail) = value.split_once("://")?;
    let i = tail.find(['/', '?', '#']).unwrap_or(tail.len());
    let rest = &tail[i..];
    if !rest.starts_with('/') {
        return Some("/");
    }
    Some(rest.split(['?', '#']).next().unwrap_or("/"))
}

pub fn path(value: &str) -> Option<String> {
    if !trusted(value) {
        return None;
    }
    let decoded = percent_decode_str(raw_path(value)?)
        .decode_utf8()
        .ok()?
        .into_owned();
    if decoded.chars().any(|c| c == '\\' || c.is_control())
        || decoded.split('/').any(|s| matches!(s, "." | ".."))
    {
        return None;
    }
    Some(decoded)
}

static PAGE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^/(?:|connect/(?:trakt|simkl)|movies/?|series/?|search/?|search/[^/]+/?|movie/[^/]+/?|series/[^/]+/?|settings(?:/player)?/?|lists(?:/(?:discover|hidden))?/?|list/[^/]+/?|continue-watching/?|shorts/?|calendar/?|(?:network|studio)/[0-9]+/?|provider/[^/]+/?|person/[^/]+/?|category/[^/]+/[^/]+/?|watch/movie/[^/]+/?|watch/tv/[^/]+/[^/]+/[^/]+/?)$").unwrap()
});
static WATCH: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^/watch/(?:movie/[^/]+|tv/[^/]+/[^/]+/[^/]+)/?$").unwrap());
pub fn page(value: &str) -> bool {
    PAGE.is_match(value)
}
pub fn watch(value: &str) -> bool {
    WATCH.is_match(value)
}

pub fn page_link(value: &str) -> Option<String> {
    if value.len() > 8192 {
        return None;
    }
    let mut value = value.to_string();
    if value
        .get(..7)
        .is_some_and(|s| s.eq_ignore_ascii_case("http://"))
    {
        let authority = value[7..].split(['/', '?', '#']).next()?;
        if !authority.contains(':') {
            value = format!("https{}", &value[4..]);
        }
    }
    let p = path(&value)?;
    (page(&p) && !p.starts_with("/connect/")).then_some(value)
}

pub fn destination(value: &str) -> String {
    if value.is_empty() {
        return "scheme=empty; host=none".into();
    }
    let Some(url) = parse(value) else {
        return "scheme=invalid; host=none".into();
    };
    let scheme = url.scheme();
    if scheme.len() > 32 {
        return "scheme=invalid; host=none".into();
    }
    let inner = if scheme == "blob" {
        parse(url.path())
    } else {
        None
    };
    let host = inner.as_ref().unwrap_or(&url).host_str().unwrap_or("none");
    let host = if host.len() <= 253
        && host
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || b".-:[]".contains(&c))
    {
        host
    } else {
        "none"
    };
    format!("scheme={scheme}; host={host}")
}

pub fn popup(value: &str, download: bool) -> &'static str {
    let lower = value.to_ascii_lowercase();
    if value.is_empty()
        || lower == "about:blank"
        || lower.starts_with("about:blank#")
        || lower.starts_with("about:blank?")
    {
        return "WAIT";
    }
    if !https(value) {
        return "BLOCK";
    }
    if crate::auth::provider(value).is_some() {
        return "AUTH";
    }
    if crate::auth::callback_provider(value).is_some() {
        return "AUTH_RETURN";
    }
    if download {
        return "DOWNLOAD";
    }
    if trusted(value) {
        "IN_APP"
    } else {
        "BLOCK"
    }
}
