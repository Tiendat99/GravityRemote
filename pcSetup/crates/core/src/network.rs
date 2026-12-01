use std::net::TcpListener;
use std::time::Duration;

use qrcode::render::svg;
use qrcode::QrCode;
use serde::{Deserialize, Serialize};

use crate::win::{run_hidden_powershell, run_privileged_powershell_script};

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

pub fn generate_pairing_qr_svg_with_ts(
    url: &str,
    pin: &str,
    tailscale_url: Option<&str>,
) -> Result<String, String> {
    let mut payload = format!("{}/?pin={}", url.trim_end_matches('/'), pin);
    if let Some(ts) = tailscale_url.map(str::trim).filter(|s| !s.is_empty()) {
        payload.push_str("&ts=");
        payload.push_str(&encode_uri_component(ts));
    }
    let code = QrCode::new(payload.as_bytes()).map_err(|e| format!("QR error: {}", e))?;
    Ok(code
        .render::<svg::Color>()
        .min_dimensions(180, 180)
        .dark_color(svg::Color("#0f172a"))
        .light_color(svg::Color("#ffffff"))
        .build())
}

fn encode_uri_component(raw: &str) -> String {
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
}
