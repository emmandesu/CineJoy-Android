use crate::{downloads::truncate, navigation};
use regex::{Captures, Regex};
use std::sync::LazyLock;
static URL: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"(?i)https?://[^\s<>"']+"#).unwrap());
static CREDENTIAL_HEADER: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r#"(?i)\b(proxy-authorization|authorization|set-cookie|cookie)(["']?[ \t]*[:=][ \t]*)[^\r\n]*"#).unwrap()
});
static SECRET: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r#"(?im)(password|passwd|code|state|error_description|token|api[_-]?key|secret|session|signature)(["']?[ \t]*[:=][ \t]*)(?:"(?:\\[^\r\n]|[^"\\\r\n])*(?:"|$)|'(?:\\[^\r\n]|[^'\\\r\n])*(?:'|$)|[^\s,;}]+)"#).unwrap()
});
static BEARER: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)Bearer\s+[^\s,;]+").unwrap());
static EMAIL: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}").unwrap());
static LONG: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[A-Za-z0-9_+/=-]{48,}").unwrap());
pub fn url(value: &str) -> String {
    let Some(u) = navigation::parse(value) else {
        return "[invalid resource]".into();
    };
    let Some(host) = u.host_str() else {
        return "[local resource]".into();
    };
    let mut path = u.path().to_owned();
    if !matches!(host, "cinejoy.pk" | "www.cinejoy.pk") {
        path = "/redacted-resource".into()
    } else if !["/_app/", "/assets/", "/brand/", "/img/", "/fonts/", "/hls/"]
        .iter()
        .any(|s| path.starts_with(s))
        && !path.ends_with('/')
    {
        path.truncate(path.rfind('/').map(|i| i + 1).unwrap_or(0));
        path.push_str("redacted-page");
    }
    format!("{}://{host}{path}", u.scheme())
}
pub fn clean(value: &str) -> String {
    let initial = truncate(value, 6000);
    let s = URL.replace_all(&initial, |c: &Captures<'_>| url(&c[0]));
    let s = CREDENTIAL_HEADER.replace_all(&s, "${1}${2}[redacted]");
    let s = BEARER.replace_all(&s, "Bearer [redacted]");
    let s = SECRET.replace_all(&s, "${1}${2}[redacted]");
    let s = EMAIL.replace_all(&s, "[email]");
    let s = LONG.replace_all(&s, "[long value]");
    truncate(
        &s.chars()
            .filter(|c| !c.is_control() || matches!(c, '\n' | '\t'))
            .collect::<String>(),
        1800,
    )
}
