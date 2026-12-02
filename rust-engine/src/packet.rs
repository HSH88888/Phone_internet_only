//! IPv4/IPv6 패킷 파서와 TUN fd 처리 루프.
//!
//! 허용하지 않은 앱의 패킷은 Android `VpnService.Builder.addDisallowedApplication`에
//! 들어가지 못하고 TUN으로 흘러 들어온다. 이 모듈은 TUN fd에서 패킷을 읽어
//! 종류(TCP/UDP/ICMP, IPv4/IPv6)와 출발지/목적지를 세고 **그대로 버린다**.
//! (허용한 앱은 VPN을 우회하므로 TUN으로 오지 않고 정상 인터넷을 쓴다.)
//!
//! 버려도 되는 이유: TUN으로 들어온 패킷은 "허용하지 않은 앱"의 것이므로
//! 전달하지 않는 것이 곧 차단이다. 대신 최근 흐름을 남겨 두어 Android 쪽에서
//! "어느 앱의 패킷이 막히고 있는지"(UID 조회) 진단할 수 있게 한다.

use std::collections::VecDeque;
use std::net::{Ipv4Addr, Ipv6Addr};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

/// 최근 흐름을 몇 개까지 남길지.
pub const MAX_RECENT_FLOWS: usize = 24;
/// TUN에서 한 번에 읽을 최대 패킷 크기.
pub const MAX_PACKET: usize = 65_535;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum IpVersion {
    V4,
    V6,
}

impl IpVersion {
    pub fn as_str(self) -> &'static str {
        match self {
            IpVersion::V4 => "v4",
            IpVersion::V6 => "v6",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Transport {
    Tcp,
    Udp,
    Icmp,
    Icmpv6,
    Other(u8),
}

impl Transport {
    pub fn from_ipv4_protocol(protocol: u8) -> Self {
        match protocol {
            6 => Transport::Tcp,
            17 => Transport::Udp,
            1 => Transport::Icmp,
            other => Transport::Other(other),
        }
    }

    pub fn from_ipv6_next_header(next: u8) -> Self {
        match next {
            6 => Transport::Tcp,
            17 => Transport::Udp,
            58 => Transport::Icmpv6,
            other => Transport::Other(other),
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Transport::Tcp => "tcp",
            Transport::Udp => "udp",
            Transport::Icmp => "icmp",
            Transport::Icmpv6 => "icmpv6",
            Transport::Other(_) => "other",
        }
    }

    /// `ConnectivityManager.getConnectionOwnerUid`에 넘길 IPPROTO 값.
    pub fn protocol_number(self) -> u8 {
        match self {
            Transport::Tcp => 6,
            Transport::Udp => 17,
            Transport::Icmp => 1,
            Transport::Icmpv6 => 58,
            Transport::Other(n) => n,
        }
    }

    pub fn is_tcp_udp(self) -> bool {
        matches!(self, Transport::Tcp | Transport::Udp)
    }
}

/// 패킷 한 개의 요약.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Flow {
    pub version: IpVersion,
    pub transport: Transport,
    pub src: String,
    pub dst: String,
    /// TCP/UDP가 아니면 0
    pub src_port: u16,
    pub dst_port: u16,
    pub length: usize,
}

impl Flow {
    /// `proto|v4|src|sport|dst|dport|len` 형식. Android가 파싱해 진단 화면에 쓴다.
    pub fn to_line(&self) -> String {
        format!(
            "{}|{}|{}|{}|{}|{}|{}",
            self.transport.as_str(),
            self.version.as_str(),
            self.src,
            self.src_port,
            self.dst,
            self.dst_port,
            self.length
        )
    }
}

fn parse_v4(buf: &[u8]) -> Option<Flow> {
    if buf.len() < 20 {
        return None;
    }
    let version = buf[0] >> 4;
    if version != 4 {
        return None;
    }
    let ihl = ((buf[0] & 0x0f) as usize) * 4;
    if ihl < 20 || buf.len() < ihl {
        return None;
    }
    let total_length = u16::from_be_bytes([buf[2], buf[3]]) as usize;
    let length = if total_length >= ihl { total_length } else { buf.len() };
    let protocol = buf[9];
    // 단편화된 패킷은 포트를 읽을 수 없다.
    let fragment_offset = u16::from_be_bytes([buf[6], buf[7]]) & 0x1fff;
    let src = Ipv4Addr::new(buf[12], buf[13], buf[14], buf[15]);
    let dst = Ipv4Addr::new(buf[16], buf[17], buf[18], buf[19]);

    let mut src_port = 0u16;
    let mut dst_port = 0u16;
    let transport = Transport::from_ipv4_protocol(protocol);
    if transport.is_tcp_udp() && fragment_offset == 0 && buf.len() >= ihl + 4 {
        src_port = u16::from_be_bytes([buf[ihl], buf[ihl + 1]]);
        dst_port = u16::from_be_bytes([buf[ihl + 2], buf[ihl + 3]]);
    }

    Some(Flow {
        version: IpVersion::V4,
        transport,
        src: src.to_string(),
        dst: dst.to_string(),
        src_port,
        dst_port,
        length,
    })
}

fn parse_v6(buf: &[u8]) -> Option<Flow> {
    if buf.len() < 40 {
        return None;
    }
    let version = buf[0] >> 4;
    if version != 6 {
        return None;
    }
    let payload_length = u16::from_be_bytes([buf[4], buf[5]]) as usize;
    let length = 40 + payload_length;
    let mut next_header = buf[6];
    let mut offset = 40usize;
    // 확장 헤더(hop-by-hop 0, routing 43, destination 60, AH 51)를 몇 단계만 따라간다.
    let mut guard = 0;
    while matches!(next_header, 0 | 43 | 60 | 51) && guard < 4 {
        if buf.len() < offset + 8 {
            break;
        }
        let header_len = if next_header == 51 {
            (buf[offset + 1] as usize + 2) * 4
        } else {
            (buf[offset + 1] as usize + 1) * 8
        };
        next_header = buf[offset];
        offset += header_len;
        guard += 1;
    }

    let src = Ipv6Addr::new(
        u16::from_be_bytes([buf[8], buf[9]]),
        u16::from_be_bytes([buf[10], buf[11]]),
        u16::from_be_bytes([buf[12], buf[13]]),
        u16::from_be_bytes([buf[14], buf[15]]),
        u16::from_be_bytes([buf[16], buf[17]]),
        u16::from_be_bytes([buf[18], buf[19]]),
        u16::from_be_bytes([buf[20], buf[21]]),
        u16::from_be_bytes([buf[22], buf[23]]),
    );
    let dst = Ipv6Addr::new(
        u16::from_be_bytes([buf[24], buf[25]]),
        u16::from_be_bytes([buf[26], buf[27]]),
        u16::from_be_bytes([buf[28], buf[29]]),
        u16::from_be_bytes([buf[30], buf[31]]),
        u16::from_be_bytes([buf[32], buf[33]]),
        u16::from_be_bytes([buf[34], buf[35]]),
        u16::from_be_bytes([buf[36], buf[37]]),
        u16::from_be_bytes([buf[38], buf[39]]),
    );

    let transport = Transport::from_ipv6_next_header(next_header);
    let mut src_port = 0u16;
    let mut dst_port = 0u16;
    if transport.is_tcp_udp() && buf.len() >= offset + 4 {
        src_port = u16::from_be_bytes([buf[offset], buf[offset + 1]]);
        dst_port = u16::from_be_bytes([buf[offset + 2], buf[offset + 3]]);
    }

    Some(Flow {
        version: IpVersion::V6,
        transport,
        src: src.to_string(),
        dst: dst.to_string(),
        src_port,
        dst_port,
        length,
    })
}

/// 패킷 하나를 해석한다. 해석할 수 없으면 `None`.
pub fn parse_packet(buf: &[u8]) -> Option<Flow> {
    if buf.is_empty() {
        return None;
    }
    match buf[0] >> 4 {
        4 => parse_v4(buf),
        6 => parse_v6(buf),
        _ => None,
    }
}

/// TUN으로 들어온 패킷 통계.
#[derive(Debug, Default)]
pub struct PacketStats {
    packets: AtomicU64,
    bytes: AtomicU64,
    ipv4: AtomicU64,
    ipv6: AtomicU64,
    tcp: AtomicU64,
    udp: AtomicU64,
    icmp: AtomicU64,
    other: AtomicU64,
    malformed: AtomicU64,
    reads: AtomicU64,
    read_errors: AtomicU64,
    recent: Mutex<VecDeque<Flow>>,
}

impl PacketStats {
    pub fn new() -> Self {
        Self::default()
    }

    /// 패킷 한 개를 기록한다(버퍼 길이와 해석 결과).
    pub fn record(&self, length: usize, flow: Option<Flow>) {
        self.packets.fetch_add(1, Ordering::Relaxed);
        self.bytes.fetch_add(length as u64, Ordering::Relaxed);
        match &flow {
            Some(flow) => {
                match flow.version {
                    IpVersion::V4 => self.ipv4.fetch_add(1, Ordering::Relaxed),
                    IpVersion::V6 => self.ipv6.fetch_add(1, Ordering::Relaxed),
                };
                match flow.transport {
                    Transport::Tcp => self.tcp.fetch_add(1, Ordering::Relaxed),
                    Transport::Udp => self.udp.fetch_add(1, Ordering::Relaxed),
                    Transport::Icmp | Transport::Icmpv6 => {
                        self.icmp.fetch_add(1, Ordering::Relaxed)
                    }
                    Transport::Other(_) => self.other.fetch_add(1, Ordering::Relaxed),
                };
                if let Ok(mut recent) = self.recent.lock() {
                    recent.push_front(flow.clone());
                    while recent.len() > MAX_RECENT_FLOWS {
                        recent.pop_back();
                    }
                }
            }
            None => {
                self.malformed.fetch_add(1, Ordering::Relaxed);
            }
        };
    }

    pub fn record_read(&self) {
        self.reads.fetch_add(1, Ordering::Relaxed);
    }

    pub fn record_read_error(&self) {
        self.read_errors.fetch_add(1, Ordering::Relaxed);
    }

    pub fn snapshot(&self) -> StatsSnapshot {
        StatsSnapshot {
            packets: self.packets.load(Ordering::Relaxed),
            bytes: self.bytes.load(Ordering::Relaxed),
            ipv4: self.ipv4.load(Ordering::Relaxed),
            ipv6: self.ipv6.load(Ordering::Relaxed),
            tcp: self.tcp.load(Ordering::Relaxed),
            udp: self.udp.load(Ordering::Relaxed),
            icmp: self
                .icmp
                .load(Ordering::Relaxed),
            other: self.other.load(Ordering::Relaxed),
            malformed: self.malformed.load(Ordering::Relaxed),
            reads: self.reads.load(Ordering::Relaxed),
            read_errors: self.read_errors.load(Ordering::Relaxed),
        }
    }

    pub fn recent_flows(&self) -> Vec<Flow> {
        self.recent
            .lock()
            .map(|recent| recent.iter().cloned().collect())
            .unwrap_or_default()
    }

    pub fn reset(&self) {
        for counter in [
            &self.packets,
            &self.bytes,
            &self.ipv4,
            &self.ipv6,
            &self.tcp,
            &self.udp,
            &self.icmp,
            &self.other,
            &self.malformed,
            &self.reads,
            &self.read_errors,
        ] {
            counter.store(0, Ordering::Relaxed);
        }
        if let Ok(mut recent) = self.recent.lock() {
            recent.clear();
        }
    }
}

/// 통계 사본(불변).
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct StatsSnapshot {
    pub packets: u64,
    pub bytes: u64,
    pub ipv4: u64,
    pub ipv6: u64,
    pub tcp: u64,
    pub udp: u64,
    pub icmp: u64,
    pub other: u64,
    pub malformed: u64,
    pub reads: u64,
    pub read_errors: u64,
}

impl StatsSnapshot {
    pub fn to_lines(&self) -> String {
        format!(
            "packets={}\nbytes={}\nipv4={}\nipv6={}\ntcp={}\nudp={}\nicmp={}\nother={}\nmalformed={}\nreads={}\nread_errors={}\nblocked_human={}\n",
            self.packets,
            self.bytes,
            self.ipv4,
            self.ipv6,
            self.tcp,
            self.udp,
            self.icmp,
            self.other,
            self.malformed,
            self.reads,
            self.read_errors,
            crate::usage::format_bytes(self.bytes)
        )
    }
}

/// 패킷 하나를 버퍼에서 처리한다(테스트에서 직접 부를 수 있게 공개).
pub fn handle_packet(buf: &[u8], stats: &PacketStats) {
    let flow = parse_packet(buf);
    stats.record(buf.len(), flow);
}

/// TUN 루프를 멈추기 위한 손잡이.
#[derive(Debug, Default)]
pub struct TunControl {
    stop: AtomicBool,
    running: AtomicBool,
}

impl TunControl {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn request_stop(&self) {
        self.stop.store(true, Ordering::SeqCst);
    }

    pub fn should_stop(&self) -> bool {
        self.stop.load(Ordering::SeqCst)
    }

    pub fn set_running(&self, running: bool) {
        self.running.store(running, Ordering::SeqCst);
    }

    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::SeqCst)
    }
}

#[cfg(unix)]
mod sys {
    use std::os::raw::{c_int, c_short, c_ulong};

    #[repr(C)]
    pub struct PollFd {
        pub fd: c_int,
        pub events: c_short,
        pub revents: c_short,
    }

    pub const POLLIN: c_short = 0x0001;
    pub const F_GETFL: c_int = 3;
    pub const F_SETFL: c_int = 4;
    /// Linux(O_NDELAY 와 같은 값).
    pub const O_NONBLOCK: c_int = 0o4000;

    extern "C" {
        pub fn poll(fds: *mut PollFd, nfds: c_ulong, timeout: c_int) -> c_int;
        pub fn fcntl(fd: c_int, cmd: c_int, ...) -> c_int;
    }
}

/// TUN fd에서 패킷을 읽어 세고 버리는 루프를 별도 스레드에서 돌린다.
///
/// fd의 소유권은 Android(`ParcelFileDescriptor`)에 있다. 이 함수는 fd를 닫지 않고
/// `read`/`poll`만 하므로, 서비스가 터널을 닫을 때 이중 close가 생기지 않는다.
#[cfg(unix)]
pub fn spawn_tun_loop(
    fd: i32,
    stats: Arc<PacketStats>,
    control: Arc<TunControl>,
) -> std::thread::JoinHandle<()> {
    use std::io::Read;
    use std::os::unix::io::FromRawFd;

    std::thread::Builder::new()
        .name("tun-loop".to_string())
        .spawn(move || {
            // ManuallyDrop: File이 fd를 닫지 않게 한다(소유권은 Java 쪽).
            let mut file = std::mem::ManuallyDrop::new(unsafe { std::fs::File::from_raw_fd(fd) });
            let mut buffer = vec![0u8; MAX_PACKET];
            // 논블로킹으로 만들어 두면 정지 요청 때 read 에서 멈춰 있지 않는다.
            unsafe {
                let flags = sys::fcntl(fd, sys::F_GETFL);
                if flags >= 0 {
                    sys::fcntl(fd, sys::F_SETFL, flags | sys::O_NONBLOCK);
                }
            }
            control.set_running(true);
            crate::log::info(&format!("TUN 루프 시작 (fd={})", fd));

            while !control.should_stop() {
                let mut poll_fd = sys::PollFd {
                    fd,
                    events: sys::POLLIN,
                    revents: 0,
                };
                let ready = unsafe { sys::poll(&mut poll_fd, 1, 250) };
                if ready < 0 {
                    // EINTR은 계속, 그 밖의 오류는 잠시 쉬었다 다시.
                    std::thread::sleep(std::time::Duration::from_millis(50));
                    continue;
                }
                if ready == 0 {
                    continue;
                }
                match file.read(&mut buffer) {
                    Ok(0) => {
                        std::thread::sleep(std::time::Duration::from_millis(10));
                    }
                    Ok(read) => {
                        stats.record_read();
                        handle_packet(&buffer[..read], &stats);
                    }
                    Err(error) => match error.kind() {
                        std::io::ErrorKind::Interrupted | std::io::ErrorKind::WouldBlock => {}
                        _ => {
                            stats.record_read_error();
                            crate::log::error(&format!("TUN read 오류: {}", error));
                            std::thread::sleep(std::time::Duration::from_millis(50));
                        }
                    },
                }
            }

            control.set_running(false);
            crate::log::info("TUN 루프 종료");
        })
        .expect("TUN 스레드를 만들 수 없습니다")
}

/// TUN이 없는 플랫폼(호스트 테스트)에서는 아무것도 하지 않는 스레드를 만든다.
#[cfg(not(unix))]
pub fn spawn_tun_loop(
    _fd: i32,
    _stats: Arc<PacketStats>,
    control: Arc<TunControl>,
) -> std::thread::JoinHandle<()> {
    std::thread::spawn(move || {
        control.set_running(false);
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ipv4_tcp_packet() -> Vec<u8> {
        let mut packet = vec![
            0x45, 0x00, 0x00, 0x3c, // version/ihl, tos, total length 60
            0x1a, 0x2b, 0x00, 0x00, // id, flags/fragment
            0x40, 0x06, 0x00, 0x00, // ttl, protocol TCP, checksum
            192, 168, 0, 2, // src
            142, 250, 74, 100, // dst
        ];
        packet.extend_from_slice(&[0xc0, 0x21]); // src port 49185
        packet.extend_from_slice(&[0x01, 0xbb]); // dst port 443
        packet.resize(60, 0);
        packet
    }

    fn ipv4_udp_packet() -> Vec<u8> {
        let mut packet = vec![
            0x45, 0x00, 0x00, 0x21, 0x00, 0x00, 0x00, 0x00, 0x40, 0x11, 0x00, 0x00, 10, 0, 0, 1,
            8, 8, 8, 8,
        ];
        packet.extend_from_slice(&[0xc3, 0x50]); // 50000
        packet.extend_from_slice(&[0x00, 0x35]); // 53
        packet.resize(33, 0);
        packet
    }

    fn ipv4_icmp_packet() -> Vec<u8> {
        let mut packet = vec![
            0x45, 0x00, 0x00, 0x54, 0x00, 0x00, 0x00, 0x00, 0x40, 0x01, 0x00, 0x00, 1, 1, 1, 1,
            1, 0, 0, 1,
        ];
        packet.resize(84, 0);
        packet
    }

    fn ipv6_tcp_packet() -> Vec<u8> {
        let mut packet = vec![0x60, 0x00, 0x00, 0x00];
        packet.extend_from_slice(&[0x00, 0x14]); // payload length 20
        packet.push(6); // next header TCP
        packet.push(64); // hop limit
        // src 2001:db8::1
        packet.extend_from_slice(&[
            0x20, 0x01, 0x0d, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1,
        ]);
        // dst 2001:db8::2
        packet.extend_from_slice(&[
            0x20, 0x01, 0x0d, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2,
        ]);
        packet.extend_from_slice(&[0xd4, 0x31]); // src port 54321
        packet.extend_from_slice(&[0x01, 0xbb]); // dst port 443
        packet.resize(60, 0);
        packet
    }

    #[test]
    fn parses_ipv4_tcp() {
        let flow = parse_packet(&ipv4_tcp_packet()).expect("flow");
        assert_eq!(flow.version, IpVersion::V4);
        assert_eq!(flow.transport, Transport::Tcp);
        assert_eq!(flow.src, "192.168.0.2");
        assert_eq!(flow.dst, "142.250.74.100");
        assert_eq!(flow.src_port, 49185);
        assert_eq!(flow.dst_port, 443);
        assert_eq!(flow.length, 60);
    }

    #[test]
    fn parses_ipv4_udp_dns() {
        let flow = parse_packet(&ipv4_udp_packet()).expect("flow");
        assert_eq!(flow.transport, Transport::Udp);
        assert_eq!(flow.dst, "8.8.8.8");
        assert_eq!(flow.dst_port, 53);
    }

    #[test]
    fn parses_ipv4_icmp_without_ports() {
        let flow = parse_packet(&ipv4_icmp_packet()).expect("flow");
        assert_eq!(flow.transport, Transport::Icmp);
        assert_eq!(flow.src_port, 0);
        assert_eq!(flow.dst_port, 0);
    }

    #[test]
    fn parses_ipv6_tcp() {
        let flow = parse_packet(&ipv6_tcp_packet()).expect("flow");
        assert_eq!(flow.version, IpVersion::V6);
        assert_eq!(flow.transport, Transport::Tcp);
        assert_eq!(flow.src, "2001:db8::1");
        assert_eq!(flow.dst, "2001:db8::2");
        assert_eq!(flow.src_port, 54321);
        assert_eq!(flow.dst_port, 443);
    }

    #[test]
    fn rejects_short_and_unknown_packets() {
        assert!(parse_packet(&[]).is_none());
        assert!(parse_packet(&[0x45]).is_none());
        assert!(parse_packet(&[0x00; 40]).is_none());
        assert!(parse_packet(&[0x70; 40]).is_none());
    }

    #[test]
    fn fragmented_packets_have_no_ports() {
        let mut packet = ipv4_tcp_packet();
        packet[6] = 0x00;
        packet[7] = 0x01; // fragment offset 1
        let flow = parse_packet(&packet).expect("flow");
        assert_eq!(flow.src_port, 0);
        assert_eq!(flow.dst_port, 0);
    }

    #[test]
    fn stats_count_every_kind() {
        let stats = PacketStats::new();
        handle_packet(&ipv4_tcp_packet(), &stats);
        handle_packet(&ipv4_udp_packet(), &stats);
        handle_packet(&ipv4_icmp_packet(), &stats);
        handle_packet(&ipv6_tcp_packet(), &stats);
        handle_packet(&[0x00; 4], &stats);

        let snapshot = stats.snapshot();
        assert_eq!(snapshot.packets, 5);
        assert_eq!(snapshot.ipv4, 3);
        assert_eq!(snapshot.ipv6, 1);
        assert_eq!(snapshot.tcp, 2);
        assert_eq!(snapshot.udp, 1);
        assert_eq!(snapshot.icmp, 1);
        assert_eq!(snapshot.malformed, 1);
        assert_eq!(snapshot.bytes, 60 + 33 + 84 + 60 + 4);
    }

    #[test]
    fn recent_flows_are_bounded_and_newest_first() {
        let stats = PacketStats::new();
        for _ in 0..(MAX_RECENT_FLOWS + 10) {
            handle_packet(&ipv4_tcp_packet(), &stats);
        }
        let recent = stats.recent_flows();
        assert_eq!(recent.len(), MAX_RECENT_FLOWS);
        assert_eq!(recent[0].dst_port, 443);
    }

    #[test]
    fn reset_clears_counters() {
        let stats = PacketStats::new();
        handle_packet(&ipv4_tcp_packet(), &stats);
        stats.record_read();
        stats.reset();
        let snapshot = stats.snapshot();
        assert_eq!(snapshot.packets, 0);
        assert_eq!(snapshot.bytes, 0);
        assert_eq!(snapshot.reads, 0);
        assert!(stats.recent_flows().is_empty());
    }

    #[test]
    fn flow_line_format() {
        let flow = parse_packet(&ipv4_tcp_packet()).unwrap();
        assert_eq!(
            flow.to_line(),
            "tcp|v4|192.168.0.2|49185|142.250.74.100|443|60"
        );
    }

    #[test]
    fn stats_lines_are_parseable() {
        let stats = PacketStats::new();
        handle_packet(&ipv4_tcp_packet(), &stats);
        let lines = stats.snapshot().to_lines();
        assert!(lines.contains("packets=1\n"));
        assert!(lines.contains("bytes=60\n"));
        assert!(lines.contains("blocked_human=60 B\n"));
    }

    #[test]
    fn transport_protocol_numbers() {
        assert_eq!(Transport::Tcp.protocol_number(), 6);
        assert_eq!(Transport::Udp.protocol_number(), 17);
        assert_eq!(Transport::Icmp.protocol_number(), 1);
        assert_eq!(Transport::Icmpv6.protocol_number(), 58);
        assert_eq!(Transport::Other(47).protocol_number(), 47);
        assert_eq!(Transport::from_ipv4_protocol(17).as_str(), "udp");
        assert_eq!(Transport::from_ipv6_next_header(58).as_str(), "icmpv6");
    }

    /// TUN 루프가 fd의 **소유권을 가져가지 않는지**(닫지 않는지) 고정한다.
    ///
    /// fd는 Android `ParcelFileDescriptor`가 소유한다. 루프가 끝나며 fd를 닫으면
    /// 서비스가 `tunnel.close()`로 한 번 더 닫아 이중 close가 되고,
    /// 이중 close는 다른 스레드의 fd를 닫아 버릴 수 있다.
    #[cfg(unix)]
    #[test]
    fn tun_loop_does_not_close_the_fd() {
        use std::os::unix::io::AsRawFd;

        let file = std::fs::File::open("/dev/null").expect("/dev/null");
        let fd = file.as_raw_fd();
        let stats = Arc::new(PacketStats::new());
        let control = Arc::new(TunControl::new());
        let thread = spawn_tun_loop(fd, Arc::clone(&stats), Arc::clone(&control));

        // 루프가 실제로 돌기 시작할 때까지 잠깐 기다린다.
        let mut started = false;
        for _ in 0..100 {
            if control.is_running() {
                started = true;
                break;
            }
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        assert!(started, "TUN 루프가 시작되지 않았다");

        control.request_stop();
        thread.join().expect("TUN 루프 스레드를 join 할 수 없습니다");
        assert!(!control.is_running());

        // F_GETFL 이 성공하면 fd가 아직 열려 있다는 뜻이다.
        let flags = unsafe { sys::fcntl(fd, sys::F_GETFL) };
        assert!(flags >= 0, "TUN 루프가 빌려온 fd를 닫아 버렸습니다");
        drop(file);
    }

    #[test]
    fn control_flag_works() {
        let control = TunControl::new();
        assert!(!control.should_stop());
        control.request_stop();
        assert!(control.should_stop());
        control.set_running(true);
        assert!(control.is_running());
    }
}
