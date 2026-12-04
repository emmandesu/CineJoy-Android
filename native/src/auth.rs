//! OAuth URL validation. Credentials and token exchange stay with CineJoy and the provider.
use crate::navigation as nav;
use regex::Regex;
use std::{collections::HashSet, sync::LazyLock};
use subtle::ConstantTimeEq;
use url::form_urlencoded;

pub const TTL: i64 = 15 * 60 * 1000;
pub fn query(value: &str) -> Result<Vec<(String, String)>, String> {
    let url = nav::parse(value).ok_or("Invalid parameters")?;
    let mut keys = HashSet::new();
    let mut result = Vec::new();
    for (k, v) in url.query_pairs() {
        if !keys.insert(k.clone().into_owned()) {
            return Err("Invalid parameters".into());
        }
        result.push((k.into_owned(), v.into_owned()));
    }
    Ok(result)
}
pub fn encode(values: &[(String, String)]) -> String {
    form_urlencoded::Serializer::new(String::new())
        .extend_pairs(values.iter().map(|(k, v)| (k, v)))
        .finish()
}
fn base(value: &str) -> &str {
    value.split(['?', '#']).next().unwrap_or(value)
}
fn get<'a>(values: &'a [(String, String)], key: &str) -> Option<&'a str> {
    values
        .iter()
        .find(|(k, _)| k == key)
        .map(|(_, v)| v.as_str())
}
pub fn callback_provider(value: &str) -> Option<&'static str> {
    if !nav::trusted(value) || value.len() > 8192 || value.contains('#') {
        return None;
    }
    match nav::raw_path(value)? {
        "/connect/trakt" => Some("trakt"),
        "/connect/simkl" => Some("simkl"),
        _ => None,
    }
}
pub fn provider(value: &str) -> Option<&'static str> {
    if !nav::https(value)
        || value.len() > 8192
        || value.contains('#')
        || nav::raw_path(value)? != "/oauth/authorize"
    {
        return None;
    }
    let u = nav::parse(value)?;
    let p = match u.host_str()? {
        "trakt.tv" | "api.trakt.tv" => "trakt",
        "simkl.com" => "simkl",
        _ => return None,
    };
    let q = query(value).ok()?;
    let redirect = get(&q, "redirect_uri")?;
    (get(&q, "response_type") == Some("code")
        && get(&q, "client_id").is_some_and(|s| !s.is_empty())
        && callback_provider(redirect) == Some(p)
        && !redirect.contains('?'))
    .then_some(p)
}
pub fn set_state(value: &str, state: &str) -> Result<String, String> {
    let mut q = query(value)?;
    if let Some((_, v)) = q.iter_mut().find(|(k, _)| k == "state") {
        *v = state.into()
    } else {
        q.push(("state".into(), state.into()))
    }
    Ok(format!("{}?{}", base(value), encode(&q)))
}
pub fn callback(
    value: &str,
    redirect: &str,
    expected: &str,
    created: i64,
    now: i64,
    original: &str,
) -> Option<String> {
    callback_provider(value)?;
    if base(value) != redirect
        || created <= 0
        || now < created
        || now.checked_sub(created)? > TTL
        || expected.is_empty()
    {
        return None;
    }
    let q = query(value).ok()?;
    let state = get(&q, "state")?;
    if !bool::from(state.as_bytes().ct_eq(expected.as_bytes())) {
        return None;
    }
    let code = get(&q, "code").filter(|s| !s.is_empty());
    let error = get(&q, "error").filter(|s| !s.is_empty());
    let mut clean = match (code, error) {
        (Some(c), None) => vec![("code".into(), c.into())],
        (None, Some(e)) => vec![("error".into(), e.into())],
        _ => return None,
    };
    if !original.is_empty() {
        clean.push(("state".into(), original.into()))
    }
    Some(format!("{redirect}?{}", encode(&clean)))
}
pub fn provider_page(provider: &str, value: &str) -> bool {
    if !nav::https(value) {
        return false;
    }
    let u = nav::parse(value).unwrap();
    match provider {
        "trakt" => matches!(
            u.host_str(),
            Some("trakt.tv" | "www.trakt.tv" | "api.trakt.tv")
        ),
        "simkl" => matches!(
            u.host_str(),
            Some("simkl.com" | "www.simkl.com" | "api.simkl.com" | "passport.simkl.com")
        ),
        _ => false,
    }
}
pub fn browser_identity(value: &str) -> bool {
    nav::https(value)
        && nav::parse(value).is_some_and(|u| {
            matches!(
                u.host_str(),
                Some("accounts.google.com" | "appleid.apple.com" | "discord.com")
            )
        })
}
static URLS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"(?i)https?://[^\s<>"']+"#).unwrap());
pub fn shared_link(value: &str) -> Option<String> {
    if value.len() > 12288 {
        return None;
    }
    let mut found = None;
    for m in URLS.find_iter(value) {
        let v = m.as_str();
        if callback_provider(v).is_none() && nav::page_link(v).is_none() {
            continue;
        }
        if found.is_some_and(|old| old != v) {
            return None;
        }
        found = Some(v);
    }
    found.map(str::to_owned)
}
