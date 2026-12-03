use std::net::{Ipv4Addr, SocketAddrV4, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use gravity_remote_core::network;

const MDNS_ADDR: Ipv4Addr = Ipv4Addr::new(224, 0, 0, 251);
const MDNS_PORT: u16 = 5353;
const SERVICE_PTR: &str = "_gravity-remote._tcp.local";
const DNSSD_META_PTR: &str = "_services._dns-sd._udp.local";

pub struct MdnsHandle {
    stop: Arc<AtomicBool>,
}

impl Drop for MdnsHandle {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::SeqCst);
    }
}

pub fn spawn_mdns_broadcaster(host_name: String, port: u16) -> MdnsHandle {
    let stop = Arc::new(AtomicBool::new(false));
    let stop_flag = Arc::clone(&stop);

    std::thread::spawn(move || {
        let Ok(sock) = bind_mdns_socket() else {
            return;
        };
        let _ = sock.set_read_timeout(Some(Duration::from_millis(400)));

        let mut last_announce = Instant::now() - Duration::from_secs(60);
        let mut cached_ips = discover_lan_ipv4s(port);
        let mut last_ip_refresh = Instant::now();
        let mut buf = [0u8; 2048];
        let dest = SocketAddrV4::new(MDNS_ADDR, MDNS_PORT);

        while !stop_flag.load(Ordering::SeqCst) {
            if last_ip_refresh.elapsed() >= Duration::from_secs(30) {
                cached_ips = discover_lan_ipv4s(port);
                last_ip_refresh = Instant::now();
            }

            if last_announce.elapsed() >= Duration::from_secs(20) {
                for ip in &cached_ips {
                    let pkt = build_announcement_packet(&host_name, port, *ip, 120);
                    let _ = sock.send_to(&pkt, dest);
                }
                last_announce = Instant::now();
            }

            if let Ok((len, _src)) = sock.recv_from(&mut buf) {
                if query_asks_for_gravity(&buf[..len], &host_name) {
                    for ip in &cached_ips {
                        let pkt = build_announcement_packet(&host_name, port, *ip, 120);
                        let _ = sock.send_to(&pkt, dest);
                    }
                }
            }
        }

        // Send goodbye TTL=0 packets on shutdown
        for ip in &cached_ips {
            let pkt = build_announcement_packet(&host_name, port, *ip, 0);
            let _ = sock.send_to(&pkt, dest);
        }
    });

    MdnsHandle { stop }
}

fn bind_mdns_socket() -> std::io::Result<UdpSocket> {
    let sock = UdpSocket::bind(SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, MDNS_PORT))
        .or_else(|_| UdpSocket::bind(SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, 0)))?;
    let _ = sock.set_multicast_loop_v4(true);
    let _ = sock.set_multicast_ttl_v4(255);
    let _ = sock.join_multicast_v4(&MDNS_ADDR, &Ipv4Addr::UNSPECIFIED);
    Ok(sock)
}

fn discover_lan_ipv4s(port: u16) -> Vec<Ipv4Addr> {
    let Ok(snap) = network::inspect_network(port) else {
        return Vec::new();
    };
    snap.ips
        .into_iter()
        .filter(|e| !e.is_virtual && !e.is_tailscale)
        .filter_map(|e| e.ip.parse::<Ipv4Addr>().ok())
        .collect()
}

pub fn sanitize_dns_label(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' {
                c
            } else {
                '-'
            }
        })
        .collect();
    let trimmed = cleaned.trim_matches('-');
    if trimmed.is_empty() {
        "gravity-pc".to_string()
    } else {
        trimmed.chars().take(48).collect()
    }
}

pub fn build_announcement_packet(host_name: &str, port: u16, ip: Ipv4Addr, ttl: u32) -> Vec<u8> {
    let label = sanitize_dns_label(host_name);
    let instance_fqdn = format!("{}.{}", label, SERVICE_PTR);
    let host_fqdn = format!("{}.local", label);

    let mut pkt = Vec::with_capacity(256);
    // DNS Header: ID=0, Flags=0x8400 (Response, Authoritative), QD=0, AN=4, NS=0, AR=0
    pkt.extend_from_slice(&0u16.to_be_bytes());
    pkt.extend_from_slice(&0x8400u16.to_be_bytes());
    pkt.extend_from_slice(&0u16.to_be_bytes());
    pkt.extend_from_slice(&4u16.to_be_bytes());
    pkt.extend_from_slice(&0u16.to_be_bytes());
    pkt.extend_from_slice(&0u16.to_be_bytes());

    // 1. PTR: _gravity-remote._tcp.local -> <label>._gravity-remote._tcp.local
    let mut ptr_rdata = Vec::new();
    encode_dns_name(&instance_fqdn, &mut ptr_rdata);
    push_rr(&mut pkt, SERVICE_PTR, 12, 0x0001, ttl, &ptr_rdata);

    // 2. SRV: <label>._gravity-remote._tcp.local -> port, host_fqdn (cache flush 0x8001)
    let mut srv_rdata = Vec::new();
    srv_rdata.extend_from_slice(&0u16.to_be_bytes()); // priority
    srv_rdata.extend_from_slice(&0u16.to_be_bytes()); // weight
    srv_rdata.extend_from_slice(&port.to_be_bytes());
    encode_dns_name(&host_fqdn, &mut srv_rdata);
    push_rr(&mut pkt, &instance_fqdn, 33, 0x8001, ttl, &srv_rdata);

    // 3. TXT: proto=2, host=<host_name>, port=<port>
    let txt_entries = [
        "proto=2".to_string(),
        format!("host={}", label),
        format!("port={}", port),
    ];
    let mut txt_rdata = Vec::new();
    for entry in &txt_entries {
        let bytes = entry.as_bytes();
        let len = bytes.len().min(255);
        txt_rdata.push(len as u8);
        txt_rdata.extend_from_slice(&bytes[..len]);
    }
    push_rr(&mut pkt, &instance_fqdn, 16, 0x8001, ttl, &txt_rdata);

    // 4. A: <label>.local -> IPv4
    push_rr(&mut pkt, &host_fqdn, 1, 0x8001, ttl, &ip.octets());

    pkt
}

fn push_rr(out: &mut Vec<u8>, name: &str, rtype: u16, rclass: u16, ttl: u32, rdata: &[u8]) {
    encode_dns_name(name, out);
    out.extend_from_slice(&rtype.to_be_bytes());
    out.extend_from_slice(&rclass.to_be_bytes());
    out.extend_from_slice(&ttl.to_be_bytes());
    out.extend_from_slice(&(rdata.len() as u16).to_be_bytes());
    out.extend_from_slice(rdata);
}

fn encode_dns_name(fqdn: &str, out: &mut Vec<u8>) {
    for part in fqdn.trim_end_matches('.').split('.') {
        let bytes = part.as_bytes();
        if bytes.is_empty() || bytes.len() > 63 {
            continue;
        }
        out.push(bytes.len() as u8);
        out.extend_from_slice(bytes);
    }
    out.push(0);
}

pub fn query_asks_for_gravity(packet: &[u8], host_name: &str) -> bool {
    if packet.len() < 12 {
        return false;
    }
    let flags = u16::from_be_bytes([packet[2], packet[3]]);
    if (flags & 0x8000) != 0 {
        return false; // Response, not a query
    }
    let qdcount = u16::from_be_bytes([packet[4], packet[5]]) as usize;
    let label = sanitize_dns_label(host_name).to_ascii_lowercase();
    let instance_fqdn = format!("{}.{}", label, SERVICE_PTR);
    let host_fqdn = format!("{}.local", label);

    let mut offset = 12usize;
    for _ in 0..qdcount.min(16) {
        let Some((qname, next_off)) = decode_dns_name(packet, offset) else {
            break;
        };
        if next_off + 4 > packet.len() {
            break;
        }
        offset = next_off + 4;
        let lower = qname.to_ascii_lowercase();
        if lower == SERVICE_PTR
            || lower == DNSSD_META_PTR
            || lower == instance_fqdn
            || lower == host_fqdn
        {
            return true;
        }
    }
    false
}

fn decode_dns_name(packet: &[u8], mut offset: usize) -> Option<(String, usize)> {
    let mut parts = Vec::new();
    let mut jumped = false;
    let mut end_offset = offset;
    let mut steps = 0usize;

    while offset < packet.len() && steps < 64 {
        steps += 1;
        let len = packet[offset];
        if len == 0 {
            if !jumped {
                end_offset = offset + 1;
            }
            return Some((parts.join("."), end_offset));
        }
        if (len & 0xC0) == 0xC0 {
            if offset + 1 >= packet.len() {
                return None;
            }
            let ptr = (((len as usize) & 0x3F) << 8) | (packet[offset + 1] as usize);
            if !jumped {
                end_offset = offset + 2;
                jumped = true;
            }
            offset = ptr;
            continue;
        }
        let l = len as usize;
        if offset + 1 + l > packet.len() {
            return None;
        }
        let label = String::from_utf8_lossy(&packet[offset + 1..offset + 1 + l]).to_string();
        parts.push(label);
        offset += 1 + l;
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_mdns_packet_and_query_matching() {
        let pkt = build_announcement_packet("DEV_PC", 8765, Ipv4Addr::new(192, 168, 1, 20), 120);
        assert!(pkt.len() > 40);
        assert_eq!(u16::from_be_bytes([pkt[2], pkt[3]]), 0x8400);
        assert_eq!(u16::from_be_bytes([pkt[6], pkt[7]]), 4);

        let mut query = Vec::new();
        query.extend_from_slice(&0u16.to_be_bytes());
        query.extend_from_slice(&0u16.to_be_bytes());
        query.extend_from_slice(&1u16.to_be_bytes());
        query.extend_from_slice(&0u16.to_be_bytes());
        query.extend_from_slice(&0u16.to_be_bytes());
        query.extend_from_slice(&0u16.to_be_bytes());
        encode_dns_name("_gravity-remote._tcp.local", &mut query);
        query.extend_from_slice(&12u16.to_be_bytes());
        query.extend_from_slice(&1u16.to_be_bytes());

        assert!(query_asks_for_gravity(&query, "DEV_PC"));
        assert!(!query_asks_for_gravity(&pkt, "DEV_PC"));
    }
}
