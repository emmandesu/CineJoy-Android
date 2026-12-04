use crate::navigation;
use regex::Regex;
use std::{collections::HashSet, sync::LazyLock};
static FLAG: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^/[A-Z]{2}/(?:flat|shiny)/(?:16|24|32|48|64)\.png$").unwrap());
static IMDB: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^tt[0-9]{5,12}$").unwrap());
pub fn mime(value: &str) -> Option<&'static str> {
    if !navigation::https(value) || value.contains('#') {
        return None;
    }
    let u = navigation::parse(value)?;
    let path = navigation::raw_path(value)?;
    if u.host_str() == Some("flagsapi.com") && u.query().is_none() && FLAG.is_match(path) {
        return Some("image/png");
    }
    if u.host_str() != Some("api.introdb.app") || !matches!(path, "/intro" | "/outro" | "/segments")
    {
        return None;
    }
    let mut keys = HashSet::new();
    for pair in u.query()?.split('&') {
        let (k, v) = pair.split_once('=')?;
        if !keys.insert(k) {
            return None;
        }
        let valid = match k {
            "imdb_id" => IMDB.is_match(v),
            "season" | "episode" => {
                !v.is_empty() && v.len() <= 5 && v.bytes().all(|c| c.is_ascii_digit())
            }
            "is_movie" => matches!(v, "true" | "false"),
            _ => false,
        };
        if !valid {
            return None;
        }
    }
    keys.contains("imdb_id").then_some("application/json")
}
