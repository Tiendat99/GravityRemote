use std::net::{Ipv4Addr, TcpListener};
use std::path::Path;
use std::time::Duration;

use qrcode::render::svg;
use qrcode::QrCode;
use serde::{Deserialize, Serialize};

use crate::win::{
    read_fresh_windows_path_entries, run_hidden_cmd, run_hidden_powershell,
    run_privileged_powershell_script,
};

pub const FIREWALL_RULE_PREFIX: &str = "AntigravityRemoteBridge-TCP-";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct IpEntry {
    pub alias: String,
    pub ip: String,
    pub is_tailscale: bool,
    pub is_virtual: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NetProfileEntry {
    pub index: String,
    pub alias: String,
    pub profile_name: String,
    pub category: String,
    pub is_virtual: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NetworkSnapshot {
    pub ips: Vec<IpEntry>,
    pub profiles: Vec<NetProfileEntry>,
    pub firewall_private_ok: bool,
    pub firewall_public_allowed: bool,
    pub firewall_detail: String,
    pub port_in_use_pid: Option<String>,
    #[serde(default)]
    pub mac_addresses: Vec<String>,
}

impl NetworkSnapshot {
    pub fn lan_urls(&self, port: u16) -> Vec<String> {
        self.ips
            .iter()
            .filter(|i| !i.is_tailscale && !i.is_virtual)
            .map(|i| format!("http://{}:{}", i.ip, port))
            .collect()
    }

    pub fn tailscale_urls(&self, port: u16) -> Vec<String> {
        self.ips
            .iter()
            .filter(|i| i.is_tailscale)
            .map(|i| format!("http://{}:{}", i.ip, port))
            .collect()
    }

    pub fn public_lan_indices(&self) -> Vec<String> {
        self.profiles
            .iter()
            .filter(|p| p.category.eq_ignore_ascii_case("Public") && !p.is_virtual)
            .map(|p| p.index.clone())
            .collect()
    }
}

pub fn is_tailscale_ip(ip: &str) -> bool {
    let mut octets = ip.split('.');
    let o1: u8 = match octets.next().and_then(|s| s.parse().ok()) {
        Some(v) => v,
        None => return false,
    };
    let o2: u8 = match octets.next().and_then(|s| s.parse().ok()) {
        Some(v) => v,
        None => return false,
    };
    o1 == 100 && (64..=127).contains(&o2)
}

pub fn is_virtual_adapter(alias: &str) -> bool {
    let low = alias.to_ascii_lowercase();
    low.contains("vethernet")
        || low.contains("vmware")
        || low.contains("virtualbox")
        || low.contains("wsl")
        || low.contains("docker")
        || low.contains("hyper-v")
        || low.contains("loopback")
}

#[derive(Debug, Clone, Default)]
pub struct NativeNetworkInterfaces {
    pub ips: Vec<IpEntry>,
    pub mac_addresses: Vec<String>,
}

/// Reads active IPv4 addresses and physical MAC addresses directly via Win32 `GetAdaptersAddresses`
/// (< 0.5ms, zero subprocesses, zero PowerShell, zero gaming/FPS impact).
#[cfg(windows)]
pub fn inspect_interfaces_native() -> NativeNetworkInterfaces {
    use std::ffi::OsString;
    use std::os::windows::ffi::OsStringExt;
    use windows_sys::Win32::Foundation::{ERROR_BUFFER_OVERFLOW, NO_ERROR};
    use windows_sys::Win32::NetworkManagement::IpHelper::{
        GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER,
        GAA_FLAG_SKIP_MULTICAST, IP_ADAPTER_ADDRESSES_LH,
    };
    use windows_sys::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};

    let mut out = NativeNetworkInterfaces::default();
    let flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
    let mut buf_len: u32 = 16 * 1024;
    let mut buf: Vec<u8> = vec![0u8; buf_len as usize];

    for _ in 0..3 {
        let rc = unsafe {
            GetAdaptersAddresses(
                AF_INET as u32,
                flags,
                std::ptr::null_mut(),
                buf.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH,
                &mut buf_len,
            )
        };
        if rc == ERROR_BUFFER_OVERFLOW {
            buf.resize(buf_len as usize + 1024, 0);
            continue;
        }
        if rc != NO_ERROR {
            return out;
        }

        let mut cur = buf.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
        while !cur.is_null() {
            unsafe {
                let adapter = &*cur;
                // IfOperStatusUp == 1, IF_TYPE_SOFTWARE_LOOPBACK == 24
                if adapter.OperStatus == 1 && adapter.IfType != 24 {
                    let alias = if !adapter.FriendlyName.is_null() {
                        let mut len = 0usize;
                        while *adapter.FriendlyName.add(len) != 0 && len < 256 {
                            len += 1;
                        }
                        let slice = std::slice::from_raw_parts(adapter.FriendlyName, len);
                        OsString::from_wide(slice).to_string_lossy().to_string()
                    } else {
                        "Adapter".to_string()
                    };

                    let alias_is_virtual = is_virtual_adapter(&alias);
                    let mut has_tailscale = alias.to_ascii_lowercase().contains("tailscale");

                    let mut uni = adapter.FirstUnicastAddress;
                    while !uni.is_null() {
                        let sa = (*uni).Address.lpSockaddr;
                        if !sa.is_null() && (*sa).sa_family == AF_INET {
                            let sin = &*(sa as *const SOCKADDR_IN);
                            let ip_bytes = sin.sin_addr.S_un.S_addr.to_ne_bytes();
                            let ipv4 = Ipv4Addr::from(ip_bytes);
                            if !ipv4.is_loopback() && !ipv4.is_link_local() && !ipv4.is_unspecified() {
                                let ip_str = ipv4.to_string();
                                let is_ts = is_tailscale_ip(&ip_str)
                                    || alias.to_ascii_lowercase().contains("tailscale");
                                if is_ts {
                                    has_tailscale = true;
                                }
                                let is_virt = !is_ts && alias_is_virtual;
                                if !out.ips.iter().any(|e| e.ip == ip_str) {
                                    out.ips.push(IpEntry {
                                        alias: alias.clone(),
                                        ip: ip_str,
                                        is_tailscale: is_ts,
                                        is_virtual: is_virt,
                                    });
                                }
                            }
                        }
                        uni = (*uni).Next;
                    }

                    if !alias_is_virtual && !has_tailscale && adapter.PhysicalAddressLength == 6 {
                        let b = &adapter.PhysicalAddress[..6];
                        if b.iter().any(|&x| x != 0) {
                            let mac = format!(
                                "{:02X}:{:02X}:{:02X}:{:02X}:{:02X}:{:02X}",
                                b[0], b[1], b[2], b[3], b[4], b[5]
                            );
                            if !out.mac_addresses.contains(&mac) {
                                out.mac_addresses.push(mac);
                            }
                        }
                    }
                }
                cur = adapter.Next;
            }
        }
        break;
    }

    out
}

#[cfg(not(windows))]
pub fn inspect_interfaces_native() -> NativeNetworkInterfaces {
    NativeNetworkInterfaces::default()
}

pub fn discover_lan_ipv4s_native() -> Vec<Ipv4Addr> {
    inspect_interfaces_native()
        .ips
        .into_iter()
        .filter(|e| !e.is_virtual && !e.is_tailscale)
        .filter_map(|e| e.ip.parse::<Ipv4Addr>().ok())
        .collect()
}

pub fn discover_mac_addresses_native() -> Vec<String> {
    inspect_interfaces_native().mac_addresses
}

pub fn inspect_network(port: u16) -> Result<NetworkSnapshot, String> {
    let rule_name = format!("{}{}", FIREWALL_RULE_PREFIX, port);
    let ps = format!(
        "$ErrorActionPreference = 'SilentlyContinue'; \
         Get-NetIPAddress -AddressFamily IPv4 | Where-Object {{ $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.AddressState -eq 'Preferred' }} | ForEach-Object {{ Write-Output \"IP|$($_.InterfaceAlias)|$($_.IPAddress)\" }}; \
         Get-NetConnectionProfile | ForEach-Object {{ Write-Output \"PROF|$($_.InterfaceIndex)|$($_.InterfaceAlias)|$($_.Name)|$($_.NetworkCategory)\" }}; \
         $rules = Get-NetFirewallRule -DisplayName '{rule}'; \
         if (-not $rules) {{ $rules = Get-NetFirewallRule -Name '{rule}' }}; \
         if ($rules) {{ \
           foreach ($r in $rules) {{ \
             $pf = ($r | Get-NetFirewallPortFilter); \
             Write-Output \"FW|$($r.Enabled)|$($r.Direction)|$($r.Action)|$($r.Profile)|$($pf.Protocol)|$($pf.LocalPort)\" \
           }} \
         }} else {{ Write-Output 'FW|NONE' }}; \
         $tcp = Get-NetTCPConnection -LocalPort {port} -State Listen | Select-Object -First 1; \
         if ($tcp) {{ Write-Output \"PORT|$($tcp.OwningProcess)\" }} else {{ Write-Output 'PORT|FREE' }}; \
         Get-NetAdapter | Where-Object {{ $_.Status -eq 'Up' -and $_.MacAddress -and ($_.Name -notlike '*Loopback*') -and ($_.Name -notlike '*vEthernet*') }} | ForEach-Object {{ Write-Output \"MAC|$($_.MacAddress)\" }}",
        rule = rule_name,
        port = port
    );

    let res = run_hidden_powershell(&ps, Duration::from_secs(15))?;
    if !res.success() && res.stdout.trim().is_empty() {
        return Err(format!("Network inspection failed: {}", res.first_line()));
    }

    let mut snap = NetworkSnapshot {
        ips: Vec::new(),
        profiles: Vec::new(),
        firewall_private_ok: false,
        firewall_public_allowed: false,
        firewall_detail: format!("Missing rule '{}'", rule_name),
        port_in_use_pid: None,
        mac_addresses: Vec::new(),
    };

    for raw_line in res.stdout.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        let parts: Vec<&str> = line.split('|').collect();
        match parts.first().copied() {
            Some("IP") if parts.len() >= 3 => {
                let alias = parts[1].trim().to_string();
                let ip = parts[2].trim().to_string();
                let is_tailscale =
                    is_tailscale_ip(&ip) || alias.to_ascii_lowercase().contains("tailscale");
                let is_virtual = !is_tailscale && is_virtual_adapter(&alias);
                snap.ips.push(IpEntry {
                    alias,
                    ip,
                    is_tailscale,
                    is_virtual,
                });
            }
            Some("PROF") if parts.len() >= 5 => {
                let alias = parts[2].trim().to_string();
                let is_virtual = is_virtual_adapter(&alias);
                snap.profiles.push(NetProfileEntry {
                    index: parts[1].trim().to_string(),
                    alias,
                    profile_name: parts[3].trim().to_string(),
                    category: parts[4].trim().to_string(),
                    is_virtual,
                });
            }
            Some("FW") => {
                if parts.get(1).copied() == Some("NONE") {
                    snap.firewall_detail = format!("Missing rule '{}'", rule_name);
                } else if parts.len() >= 7 {
                    let enabled = parts[1].eq_ignore_ascii_case("True");
                    let dir = parts[2];
                    let action = parts[3];
                    let profile = parts[4];
                    let proto = parts[5];
                    let local_port = parts[6];
                    let prof_lower = profile.to_ascii_lowercase();
                    let allows_private = prof_lower.contains("private");
                    let allows_public = prof_lower.contains("public") || prof_lower == "any";

                    if enabled
                        && dir.eq_ignore_ascii_case("Inbound")
                        && action.eq_ignore_ascii_case("Allow")
                        && proto.eq_ignore_ascii_case("TCP")
                        && local_port == port.to_string()
                    {
                        if allows_public {
                            snap.firewall_public_allowed = true;
                        }
                        if allows_private && !allows_public {
                            snap.firewall_private_ok = true;
                        }
                    }
                    snap.firewall_detail = format!(
                        "Enabled={}, Dir={}, Action={}, Profile={}, {}/{}",
                        parts[1], dir, action, profile, proto, local_port
                    );
                }
            }
            Some("PORT") if parts.len() >= 2 => {
                if parts[1] != "FREE" {
                    snap.port_in_use_pid = Some(parts[1].to_string());
                }
            }
            Some("MAC") if parts.len() >= 2 => {
                let mac = parts[1].trim().replace('-', ":").to_ascii_uppercase();
                if mac.len() == 17 && !snap.mac_addresses.contains(&mac) {
                    snap.mac_addresses.push(mac);
                }
            }
            _ => {}
        }
    }

    if snap.ips.is_empty() || snap.mac_addresses.is_empty() {
        let native = inspect_interfaces_native();
        if snap.ips.is_empty() {
            snap.ips = native.ips;
        }
        if snap.mac_addresses.is_empty() {
            snap.mac_addresses = native.mac_addresses;
        }
    }

    Ok(snap)
}

pub fn can_bind_port(port: u16) -> Result<(), String> {
    TcpListener::bind(("0.0.0.0", port))
        .map(|_| ())
        .map_err(|e| format!("Cannot bind 0.0.0.0:{}: {}", port, e))
}

/// Switches any active physical Public network profiles to Private and installs a strict
/// Private-only Windows Firewall rule for `<port>/TCP`.
pub fn apply_firewall_and_private_profile(port: u16, public_indices: &[String]) -> Result<(), String> {
    let rule_name = format!("{}{}", FIREWALL_RULE_PREFIX, port);
    let mut lines = vec!["$ErrorActionPreference = 'Stop'".to_string()];

    for idx in public_indices {
        lines.push(format!(
            "Set-NetConnectionProfile -InterfaceIndex {} -NetworkCategory Private",
            idx
        ));
    }

    lines.push(format!(
        "Get-NetFirewallRule -DisplayName '{}' -ErrorAction SilentlyContinue | Remove-NetFirewallRule -ErrorAction SilentlyContinue",
        rule_name
    ));
    lines.push(format!(
        "Get-NetFirewallRule -Name '{}' -ErrorAction SilentlyContinue | Remove-NetFirewallRule -ErrorAction SilentlyContinue",
        rule_name
    ));
    lines.push(format!(
        "New-NetFirewallRule -DisplayName '{rule}' -Name '{rule}' -Direction Inbound -Protocol TCP -LocalPort {port} -Action Allow -Profile Private -EdgeTraversalPolicy Block -Enabled True | Out-Null",
        rule = rule_name,
        port = port
    ));

    run_privileged_powershell_script(&lines.join("\r\n"))
}

pub fn remove_firewall_rule(port: u16) -> Result<(), String> {
    let rule_name = format!("{}{}", FIREWALL_RULE_PREFIX, port);
    let script = format!(
        "Get-NetFirewallRule -DisplayName '{rule}' -ErrorAction SilentlyContinue | Remove-NetFirewallRule -ErrorAction SilentlyContinue; \
         Get-NetFirewallRule -Name '{rule}' -ErrorAction SilentlyContinue | Remove-NetFirewallRule -ErrorAction SilentlyContinue",
        rule = rule_name
    );
    run_privileged_powershell_script(&script)
}

pub fn generate_pairing_qr_svg(url: &str, pin: &str) -> Result<String, String> {
    generate_pairing_qr_svg_with_ts(url, pin, None)
}

pub fn generate_qr_svg_raw(payload: &str) -> Result<String, String> {
    let code = QrCode::new(payload.as_bytes()).map_err(|e| format!("QR error: {}", e))?;
    Ok(code
        .render::<svg::Color>()
        .min_dimensions(180, 180)
        .dark_color(svg::Color("#0f172a"))
        .light_color(svg::Color("#ffffff"))
        .build())
}

pub fn build_pairing_qr_payload(
    url: &str,
    pin: &str,
    tailscale_url: Option<&str>,
) -> String {
    let mut payload = format!("{}/?pin={}", url.trim_end_matches('/'), pin);
    if let Some(ts) = tailscale_url.map(str::trim).filter(|s| !s.is_empty()) {
        payload.push_str("&ts=");
        payload.push_str(&encode_uri_component(ts));
    }
    payload
}

pub fn generate_qr_matrix(payload: &str) -> Result<(usize, Vec<bool>), String> {
    let code = QrCode::new(payload.as_bytes()).map_err(|e| format!("QR error: {}", e))?;
    let size = code.width();
    let modules = code
        .to_colors()
        .into_iter()
        .map(|c| c == qrcode::Color::Dark)
        .collect();
    Ok((size, modules))
}

pub fn generate_pairing_qr_svg_with_ts(
    url: &str,
    pin: &str,
    tailscale_url: Option<&str>,
) -> Result<String, String> {
    let payload = build_pairing_qr_payload(url, pin, tailscale_url);
    generate_qr_svg_raw(&payload)
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
pub struct TailscaleServeStatus {
    pub installed: bool,
    pub exe_path: Option<String>,
    pub dns_name: Option<String>,
    pub https_url: Option<String>,
    pub serve_active: bool,
    pub error: Option<String>,
}

pub fn find_tailscale_executable() -> Option<String> {
    let candidates = [
        r"C:\Program Files\Tailscale\tailscale.exe",
        r"C:\Program Files (x86)\Tailscale\tailscale.exe",
    ];
    for c in candidates {
        if Path::new(c).is_file() {
            return Some(c.to_string());
        }
    }
    for dir in read_fresh_windows_path_entries() {
        let p = Path::new(&dir).join("tailscale.exe");
        if p.is_file() {
            return Some(p.to_string_lossy().to_string());
        }
    }
    None
}

pub fn parse_tailscale_dns_name(status_json: &str) -> Option<String> {
    let val: serde_json::Value = serde_json::from_str(status_json).ok()?;
    let raw = val
        .get("Self")
        .and_then(|s| s.get("DNSName"))
        .and_then(|v| v.as_str())?
        .trim()
        .trim_end_matches('.');
    if raw.is_empty() {
        None
    } else {
        Some(raw.to_string())
    }
}

pub fn parse_tailscale_serve_active(serve_json: &str, target_port: u16) -> bool {
    let trimmed = serve_json.trim();
    if trimmed.is_empty() || trimmed == "{}" || trimmed == "null" {
        return false;
    }
    let needle_ip = format!("127.0.0.1:{}", target_port);
    let needle_host = format!("localhost:{}", target_port);
    let needle_ip_bare = format!("://127.0.0.1:{}", target_port);
    trimmed.contains(&needle_ip)
        || trimmed.contains(&needle_host)
        || trimmed.contains(&needle_ip_bare)
}

pub fn inspect_tailscale_serve_status(port: u16) -> TailscaleServeStatus {
    let Some(exe) = find_tailscale_executable() else {
        return TailscaleServeStatus::default();
    };
    let mut out = TailscaleServeStatus {
        installed: true,
        exe_path: Some(exe.clone()),
        ..Default::default()
    };
    match run_hidden_cmd(&exe, &["status", "--json"], None, Duration::from_secs(4)) {
        Ok(res) if res.success() => {
            if let Some(dns) = parse_tailscale_dns_name(&res.stdout) {
                out.https_url = Some(format!("https://{}", dns));
                out.dns_name = Some(dns);
            }
        }
        Ok(res) => {
            let msg = res.stderr.trim();
            if !msg.is_empty() {
                out.error = Some(msg.to_string());
            }
        }
        Err(e) => {
            out.error = Some(e);
        }
    }
    if let Ok(res) = run_hidden_cmd(
        &exe,
        &["serve", "status", "--json"],
        None,
        Duration::from_secs(4),
    ) {
        if res.success() {
            out.serve_active = parse_tailscale_serve_active(&res.stdout, port);
        }
    }
    out
}

pub fn enable_tailscale_serve_https(port: u16) -> Result<TailscaleServeStatus, String> {
    let exe = find_tailscale_executable()
        .ok_or_else(|| "Tailscale is not installed on this PC.".to_string())?;
    let target = format!("http://127.0.0.1:{}", port);
    let res = run_hidden_cmd(
        &exe,
        &["serve", "--bg", "https", "/", &target],
        None,
        Duration::from_secs(8),
    )?;
    if !res.success() {
        let msg = res.stderr.trim();
        let fallback = res.stdout.trim();
        return Err(if !msg.is_empty() {
            msg.to_string()
        } else if !fallback.is_empty() {
            fallback.to_string()
        } else {
            format!("tailscale serve failed (exit {})", res.code)
        });
    }
    Ok(inspect_tailscale_serve_status(port))
}

pub fn disable_tailscale_serve_https(port: u16) -> Result<TailscaleServeStatus, String> {
    let exe = find_tailscale_executable()
        .ok_or_else(|| "Tailscale is not installed on this PC.".to_string())?;
    let res = run_hidden_cmd(
        &exe,
        &["serve", "--https=443", "off"],
        None,
        Duration::from_secs(8),
    )?;
    if !res.success() {
        let msg = res.stderr.trim();
        return Err(if msg.is_empty() {
            format!("tailscale serve off failed (exit {})", res.code)
        } else {
            msg.to_string()
        });
    }
    Ok(inspect_tailscale_serve_status(port))
}

pub fn encode_uri_component(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len() * 2);
    for b in raw.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(*b as char);
            }
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_tailscale_and_virtual_detection() {
        assert!(is_tailscale_ip("100.64.1.2"));
        assert!(is_tailscale_ip("100.101.20.30"));
        assert!(!is_tailscale_ip("192.168.1.5"));
        assert!(is_virtual_adapter("vEthernet (WSL)"));
        assert!(!is_virtual_adapter("Wi-Fi"));
    }

    #[test]
    fn test_qr_svg_generation() {
        let svg = generate_pairing_qr_svg("http://192.168.1.25:8765", "482910").unwrap();
        assert!(svg.contains("<svg"));
    }

    #[test]
    fn test_qr_matrix_generation() {
        let payload = build_pairing_qr_payload(
            "http://192.168.1.25:8765",
            "482910",
            Some("http://100.64.0.9:8765"),
        );
        let (size, modules) = generate_qr_matrix(&payload).unwrap();
        assert!(size >= 21);
        assert_eq!(modules.len(), size * size);
        assert!(modules.iter().any(|&b| b));
        assert!(modules.iter().any(|&b| !b));
    }

    #[test]
    fn test_native_network_inspection_is_fast_and_safe() {
        let start = std::time::Instant::now();
        let native = inspect_interfaces_native();
        assert!(start.elapsed() < Duration::from_secs(2));
        for mac in &native.mac_addresses {
            assert_eq!(mac.len(), 17);
        }
    }

    #[test]
    fn test_parse_tailscale_dns_name_and_serve_status_json() {
        let status_json = r#"{"Self":{"DNSName":"workstation-pc.tail1234.ts.net."}}"#;
        assert_eq!(
            parse_tailscale_dns_name(status_json).as_deref(),
            Some("workstation-pc.tail1234.ts.net")
        );
        assert_eq!(parse_tailscale_dns_name(r#"{"Self":{"DNSName":""}}"#), None);

        let serve_on = r#"{"Web":{"workstation-pc.tail1234.ts.net:443":{"Handlers":{"/":{"Proxy":"http://127.0.0.1:8765"}}}}}"#;
        assert!(parse_tailscale_serve_active(serve_on, 8765));
        assert!(!parse_tailscale_serve_active(serve_on, 9999));
        assert!(!parse_tailscale_serve_active("{}", 8765));
    }
}
