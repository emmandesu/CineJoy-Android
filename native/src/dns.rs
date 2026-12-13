//! App-scoped DNS over HTTPS. Pinned bootstrap IPs, verified TLS, no system-DNS or proxy fallback.
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use hickory_proto::{
    op::{Message, MessageType, OpCode, Query, ResponseCode},
    rr::{DNSClass, Name, RData, RecordType},
};
use reqwest::blocking::Client;
use std::{
    collections::{HashMap, HashSet},
    io::Read,
    net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr},
    sync::{LazyLock, Mutex},
    time::Duration,
};

pub struct Provider {
    pub mode: &'static str,
    pub label: &'static str,
    pub description: &'static str,
    pub endpoint: &'static str,
    pub bootstrap: &'static [&'static str],
}
pub const PROVIDERS: &[Provider] = &[
    Provider {
        mode: "system",
        label: "System DNS",
        description: "Uses your device DNS, including NextDNS if configured.",
        endpoint: "",
        bootstrap: &[],
    },
    Provider {
        mode: "adguard",
        label: "AdGuard DNS over HTTPS",
        description: "Filters ads and trackers.",
        endpoint: "https://dns.adguard-dns.com/dns-query",
        bootstrap: &["94.140.14.14", "94.140.15.15"],
    },
    Provider {
        mode: "controld",
        label: "Control D DNS over HTTPS",
        description: "Ads & Tracking preset (P2).",
        endpoint: "https://freedns.controld.com/p2",
        bootstrap: &["76.76.2.11", "76.76.10.11"],
    },
    Provider {
        mode: "quad9",
        label: "Quad9 DNS over HTTPS",
        description: "Threat protection; not an ad-blocking preset.",
        endpoint: "https://dns.quad9.net/dns-query",
        bootstrap: &["9.9.9.9", "149.112.112.112"],
    },
    Provider {
        mode: "cloudflare",
        label: "Cloudflare DNS over HTTPS",
        description: "Standard 1.1.1.1; does not filter ads.",
        endpoint: "https://cloudflare-dns.com/dns-query",
        bootstrap: &["1.1.1.1", "1.0.0.1"],
    },
    Provider {
        mode: "google",
        label: "Google DNS over HTTPS",
        description: "General-purpose DNS; not an ad-blocking preset.",
        endpoint: "https://dns.google/dns-query",
        bootstrap: &["8.8.8.8", "8.8.4.4"],
    },
];
pub fn provider(mode: &str) -> &'static Provider {
    PROVIDERS
        .iter()
        .find(|p| p.mode == mode)
        .unwrap_or(&PROVIDERS[0])
}
pub fn public(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(ip) => {
            let [a, b, c, _] = ip.octets();
            a != 0
                && a != 127
                && a < 224
                && !ip.is_private()
                && !ip.is_link_local()
                && !(a == 100 && (64..=127).contains(&b))
                && !(a == 198 && (b == 18 || b == 19))
                && !(a == 192 && b == 0 && c == 0)
        }
        IpAddr::V6(ip) => {
            if let Some(v4) = ip.to_ipv4_mapped() {
                return public(IpAddr::V4(v4));
            }
            let b = ip.octets();
            let local = ip.is_unspecified()
                || ip.is_loopback()
                || ip.is_multicast()
                || (b[0] & 0xfe) == 0xfc
                || (b[0] == 0xfe && (b[1] & 0xc0) == 0x80)
                || (b[0] == 0xfe && (b[1] & 0xc0) == 0xc0)
                || b[..12] == [0; 12];
            !local
        }
    }
}
pub fn public_bytes(bytes: &[u8]) -> bool {
    match bytes.len() {
        4 => public(IpAddr::V4(Ipv4Addr::from(
            <[u8; 4]>::try_from(bytes).unwrap(),
        ))),
        16 => public(IpAddr::V6(Ipv6Addr::from(
            <[u8; 16]>::try_from(bytes).unwrap(),
        ))),
        _ => false,
    }
}
pub fn host(value: &str) -> Result<String, String> {
    let h = value.trim_end_matches('.').to_ascii_lowercase();
    if h.is_empty()
        || h.len() > 253
        || !h.is_ascii()
        || !h.contains('.')
        || h.parse::<IpAddr>().is_ok()
        || h.split('.').any(|s| {
            s.is_empty()
                || s.len() > 63
                || s.starts_with('-')
                || s.ends_with('-')
                || !s.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-')
        })
        || [
            ".localhost",
            ".local",
            ".internal",
            ".lan",
            ".home",
            ".arpa",
        ]
        .iter()
        .any(|s| h.ends_with(s))
    {
        return Err("Invalid public DNS hostname".into());
    }
    Ok(h)
}
pub fn packet(host: &str, kind: RecordType) -> Result<Vec<u8>, String> {
    let name = Name::from_ascii(format!("{}.", host.trim_end_matches('.')))
        .map_err(|_| "Invalid DNS name")?;
    let mut m = Message::new();
    m.set_id(0)
        .set_message_type(MessageType::Query)
        .set_op_code(OpCode::Query)
        .set_recursion_desired(true)
        .add_query(Query::query(name, kind));
    m.to_vec().map_err(|_| "Invalid DNS query".into())
}
pub fn answers(data: &[u8], host: &str, kind: RecordType) -> Result<Vec<IpAddr>, String> {
    if data.len() > 65535 {
        return Err("DNS response too large".into());
    }
    // CVE-2026-123570: hickory-proto 0.24 preallocates from the header counts.
    // Require the counts to fit in the received packet before handing it to the decoder.
    let header = data.get(..12).ok_or("Invalid DNS response")?;
    let count = |offset: usize| usize::from(u16::from_be_bytes([header[offset], header[offset + 1]]));
    let records = count(6) + count(8) + count(10);
    // Even a root-name question takes five bytes and a root-name resource record takes eleven.
    if count(4) != 1 || data.len() < 12 + 5 + 11 * records {
        return Err("Invalid DNS section counts".into());
    }
    let m = Message::from_vec(data).map_err(|_| "Invalid DNS response")?;
    let name = Name::from_ascii(format!("{}.", host.trim_end_matches('.')))
        .map_err(|_| "Invalid DNS name")?;
    if m.message_type() != MessageType::Response
        || m.op_code() != OpCode::Query
        || m.id() != 0
        || m.truncated()
        || m.queries().len() != 1
        || m.queries()[0].name() != &name
        || m.queries()[0].query_type() != kind
        || m.queries()[0].query_class() != DNSClass::IN
    {
        return Err("Mismatched DNS response".into());
    }
    if m.response_code() == ResponseCode::NXDomain {
        return Err("NXDOMAIN — hostname missing or filtered by this resolver".into());
    }
    if m.response_code() != ResponseCode::NoError {
        return Err(format!("DNS server returned {}", m.response_code()));
    }
    let mut names = HashSet::from([name]);
    // Follow only the answer's CNAME chain; unrelated additional records cannot become destinations.
    for _ in 0..16 {
        let mut added = false;
        for r in m.answers() {
            if r.dns_class() == DNSClass::IN && names.contains(r.name()) {
                if let Some(RData::CNAME(n)) = r.data() {
                    added |= names.insert(n.0.clone());
                }
            }
        }
        if !added {
            break;
        }
    }
    let mut out = Vec::new();
    for r in m.answers() {
        if r.dns_class() != DNSClass::IN || !names.contains(r.name()) {
            continue;
        }
        let ip = match r.data() {
            Some(RData::A(a)) if kind == RecordType::A => Some(IpAddr::V4(a.0)),
            Some(RData::AAAA(a)) if kind == RecordType::AAAA => Some(IpAddr::V6(a.0)),
            _ => None,
        };
        if let Some(ip) = ip {
            if !public(ip) {
                return Err("No public DNS address; response is filtered or local".into());
            }
            if !out.contains(&ip) {
                out.push(ip)
            }
        }
    }
    Ok(out)
}
static CLIENTS: LazyLock<Mutex<HashMap<&'static str, Client>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));
fn client(p: &'static Provider) -> Result<Client, String> {
    let mut clients = CLIENTS.lock().map_err(|_| "DNS client unavailable")?;
    if let Some(c) = clients.get(p.mode) {
        return Ok(c.clone());
    }
    let url = url::Url::parse(p.endpoint).map_err(|_| "Invalid resolver")?;
    let ips: Vec<SocketAddr> = p
        .bootstrap
        .iter()
        .filter_map(|s| s.parse::<IpAddr>().ok())
        .map(|ip| SocketAddr::new(ip, 443))
        .collect();
    let c = Client::builder()
        .https_only(true)
        .no_proxy()
        .redirect(reqwest::redirect::Policy::none())
        .resolve_to_addrs(url.host_str().ok_or("Invalid resolver")?, &ips)
        .connect_timeout(Duration::from_secs(3))
        .timeout(Duration::from_secs(4))
        .build()
        .map_err(|_| "Unable to create verified HTTPS resolver")?;
    clients.insert(p.mode, c.clone());
    Ok(c)
}
fn lookup_kind(
    c: &Client,
    p: &Provider,
    host: &str,
    kind: RecordType,
) -> Result<Vec<IpAddr>, String> {
    let url = format!(
        "{}?dns={}",
        p.endpoint,
        URL_SAFE_NO_PAD.encode(packet(host, kind)?)
    );
    let response = c
        .get(url)
        .header("Accept", "application/dns-message")
        .send()
        .map_err(|e| {
            if e.is_timeout() {
                "DNS lookup timed out"
            } else if e.is_connect() {
                "DNS HTTPS connection failed"
            } else {
                "DNS HTTPS request failed"
            }
        })?;
    if response.status() != reqwest::StatusCode::OK {
        return Err(format!("DNS HTTPS status {}", response.status().as_u16()));
    }
    if !response
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .is_some_and(|v| {
            v.split(';')
                .next()
                .unwrap_or("")
                .trim()
                .eq_ignore_ascii_case("application/dns-message")
        })
    {
        return Err("Wrong DNS response content type".into());
    }
    let mut data = Vec::new();
    response
        .take(65536)
        .read_to_end(&mut data)
        .map_err(|_| "Unable to read DNS response")?;
    answers(&data, host, kind)
}
pub fn lookup(mode: &str, hostname: &str) -> Result<String, String> {
    let p = provider(mode);
    if p.mode == "system" {
        return Err("System DNS must use the Android resolver".into());
    }
    if let Ok(ip) = hostname.parse::<IpAddr>() {
        return if public(ip) {
            Ok(ip.to_string())
        } else {
            Err("No public DNS address".into())
        };
    }
    let host = host(hostname)?;
    let c = client(p)?;
    let a = lookup_kind(&c, p, &host, RecordType::A);
    // A filtering response must never trigger a different resolver or a bypass via AAAA.
    if a.as_ref()
        .err()
        .is_some_and(|e| e.contains("NXDOMAIN") || e.contains("filtered or local"))
    {
        return a.map(|_| String::new());
    }
    let aaaa = lookup_kind(&c, p, &host, RecordType::AAAA);
    if aaaa
        .as_ref()
        .err()
        .is_some_and(|e| e.contains("NXDOMAIN") || e.contains("filtered or local"))
    {
        return aaaa.map(|_| String::new());
    }
    let mut out = a.clone().unwrap_or_default();
    out.extend(aaaa.clone().unwrap_or_default());
    if out.is_empty() {
        return Err(a
            .err()
            .or(aaaa.err())
            .unwrap_or("No public DNS address".into()));
    }
    Ok(out
        .iter()
        .map(ToString::to_string)
        .collect::<Vec<_>>()
        .join("\n"))
}
