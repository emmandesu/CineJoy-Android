pub fn file_response(mime: &str, disposition: &str, path: &str) -> bool {
    let m = mime.to_ascii_lowercase();
    if ["text/html", "application/xhtml", "application/json"]
        .iter()
        .any(|s| m.contains(s))
    {
        return false;
    }
    let suffix = path.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
    disposition.to_ascii_lowercase().contains("attachment")
        || m.starts_with("video/")
        || m.starts_with("audio/")
        || m.contains("octet-stream")
        || m.contains("zip")
        || (path.contains('.')
            && matches!(
                suffix.as_str(),
                "mp4"
                    | "mkv"
                    | "webm"
                    | "mov"
                    | "m4v"
                    | "mp3"
                    | "m4a"
                    | "flac"
                    | "srt"
                    | "vtt"
                    | "zip"
            ))
}
pub fn truncate(value: &str, units: usize) -> String {
    let mut n = 0;
    value
        .chars()
        .take_while(|c| {
            n += c.len_utf16();
            n <= units
        })
        .collect()
}
pub fn filename(value: &str) -> String {
    let s: String = value
        .chars()
        .map(|c| {
            if c.is_control() || "\\/:*?\"<>|".contains(c) {
                '_'
            } else {
                c
            }
        })
        .collect();
    let s = s.trim_start_matches('.').trim();
    if s.is_empty() {
        return "CineJoy-download".into();
    }
    if s.encode_utf16().count() <= 150 {
        return s.into();
    }
    let ext = s
        .rfind('.')
        .filter(|&p| p > 0 && s[p..].encode_utf16().count() < 10)
        .map(|p| &s[p..])
        .unwrap_or("");
    format!("{}{}", truncate(s, 150 - ext.encode_utf16().count()), ext)
}
pub fn percent(downloaded: i64, total: i64) -> i32 {
    if total <= 0 {
        -1
    } else {
        ((100_i128 * downloaded as i128) / total as i128).clamp(0, 100) as i32
    }
}
