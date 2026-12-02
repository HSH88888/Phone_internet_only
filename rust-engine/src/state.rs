//! 방화벽 상태 기계.
//!
//! 엔진이 "지금 무엇을 해야 하는가"를 한 곳에서 판단한다.
//! 허용 목록(여러 앱) + 현재 네트워크 종류 + 와이파이 일시정지 설정을 합쳐
//! [`FirewallState`]를 만들고, 그 상태가 터널을 필요로 하는지 알려 준다.
//!
//! ```text
//!        (켜기)                (네트워크 연결)
//!  Off ──────────▶ Starting ──────────────▶ Active
//!   ▲                  │                      │
//!   │   (허용 앱 0개)   │   (와이파이 + 일시정지)  │
//!   └──────────────────┴──────────────▶ PausedOnWifi
//! ```

/// 네트워크 종류(Android `ConnectivityManager` 전송 방식에서 온다).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum NetworkKind {
    /// 연결 없음
    None,
    Wifi,
    Cellular,
    Other,
}

impl NetworkKind {
    /// Kotlin 쪽에서 0=NONE, 1=WIFI, 2=CELLULAR, 3=OTHER 로 넘긴다.
    pub fn from_index(index: i32) -> Self {
        match index {
            1 => NetworkKind::Wifi,
            2 => NetworkKind::Cellular,
            3 => NetworkKind::Other,
            _ => NetworkKind::None,
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            NetworkKind::None => "none",
            NetworkKind::Wifi => "wifi",
            NetworkKind::Cellular => "cellular",
            NetworkKind::Other => "other",
        }
    }

    pub fn is_wifi(self) -> bool {
        matches!(self, NetworkKind::Wifi)
    }
}

/// 방화벽 상태.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum FirewallState {
    /// 꺼짐
    Off,
    /// 켜는 중(터널 준비)
    Starting,
    /// 차단 중
    Active,
    /// 와이파이에서는 잠시 멈춤
    PausedOnWifi,
}

impl FirewallState {
    pub fn as_str(self) -> &'static str {
        match self {
            FirewallState::Off => "off",
            FirewallState::Starting => "starting",
            FirewallState::Active => "active",
            FirewallState::PausedOnWifi => "paused_on_wifi",
        }
    }

    pub fn label_ko(self) -> &'static str {
        match self {
            FirewallState::Off => "꺼짐",
            FirewallState::Starting => "시작 중",
            FirewallState::Active => "차단 중",
            FirewallState::PausedOnWifi => "와이파이 · 일시정지",
        }
    }

    /// 지금 터널이 패킷을 막고 있는가.
    pub fn is_blocking(self) -> bool {
        matches!(self, FirewallState::Active)
    }
}

/// 사용자 설정(엔진이 보는 값).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FirewallSettings {
    /// 방화벽 켜짐
    pub enabled: bool,
    /// 와이파이에서는 멈춤
    pub pause_on_wifi: bool,
    /// 허용 목록에 든 앱 수
    pub allowed_count: usize,
}

impl FirewallSettings {
    pub fn new(enabled: bool, pause_on_wifi: bool, allowed_count: usize) -> Self {
        Self {
            enabled,
            pause_on_wifi,
            allowed_count,
        }
    }
}

/// 판단 결과.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FirewallDecision {
    pub state: FirewallState,
    /// 터널(VpnService)을 띄워야 하는가
    pub tunnel_needed: bool,
    pub reason: &'static str,
}

impl FirewallDecision {
    fn new(state: FirewallState, tunnel_needed: bool, reason: &'static str) -> Self {
        Self {
            state,
            tunnel_needed,
            reason,
        }
    }

    pub fn to_line(self) -> String {
        format!(
            "state={};tunnel_needed={};state_label={};reason={}",
            self.state.as_str(),
            self.tunnel_needed,
            self.state.label_ko(),
            self.reason
        )
    }
}

/// 설정과 네트워크로 지금 상태를 판단한다.
///
/// 허용 앱이 하나도 없으면 터널을 띄우지 않는다. (모든 앱을 막아 버리는 사고 방지)
pub fn decide(settings: FirewallSettings, network: NetworkKind) -> FirewallDecision {
    if !settings.enabled {
        return FirewallDecision::new(FirewallState::Off, false, "사용자가 껐습니다");
    }
    if settings.allowed_count == 0 {
        return FirewallDecision::new(
            FirewallState::Off,
            false,
            "허용 앱이 없어 터널을 만들지 않습니다",
        );
    }
    if settings.pause_on_wifi && network.is_wifi() {
        return FirewallDecision::new(
            FirewallState::PausedOnWifi,
            false,
            "와이파이에서는 멈추도록 설정됨",
        );
    }
    FirewallDecision::new(FirewallState::Active, true, "허용 앱만 데이터 사용")
}

/// 켜는 도중 표시용 상태.
pub fn starting() -> FirewallDecision {
    FirewallDecision::new(FirewallState::Starting, true, "터널을 준비하는 중")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn off_when_disabled() {
        let decision = decide(FirewallSettings::new(false, false, 3), NetworkKind::Cellular);
        assert_eq!(decision.state, FirewallState::Off);
        assert!(!decision.tunnel_needed);
    }

    #[test]
    fn off_when_no_app_allowed() {
        let decision = decide(FirewallSettings::new(true, false, 0), NetworkKind::Cellular);
        assert_eq!(decision.state, FirewallState::Off);
        assert!(!decision.tunnel_needed);
        assert!(decision.reason.contains("허용 앱"));
    }

    #[test]
    fn active_on_cellular_with_apps() {
        let decision = decide(FirewallSettings::new(true, false, 2), NetworkKind::Cellular);
        assert_eq!(decision.state, FirewallState::Active);
        assert!(decision.tunnel_needed);
        assert!(decision.state.is_blocking());
    }

    #[test]
    fn paused_on_wifi_when_pause_enabled() {
        let decision = decide(FirewallSettings::new(true, true, 2), NetworkKind::Wifi);
        assert_eq!(decision.state, FirewallState::PausedOnWifi);
        assert!(!decision.tunnel_needed);
        assert!(!decision.state.is_blocking());
    }

    #[test]
    fn stays_active_on_wifi_without_pause() {
        let decision = decide(FirewallSettings::new(true, false, 2), NetworkKind::Wifi);
        assert_eq!(decision.state, FirewallState::Active);
    }

    #[test]
    fn active_without_network_keeps_tunnel() {
        let decision = decide(FirewallSettings::new(true, false, 1), NetworkKind::None);
        assert_eq!(decision.state, FirewallState::Active);
        assert!(decision.tunnel_needed);
    }

    #[test]
    fn disabled_wins_over_wifi_pause() {
        let decision = decide(FirewallSettings::new(false, true, 3), NetworkKind::Wifi);
        assert_eq!(decision.state, FirewallState::Off);
    }

    #[test]
    fn empty_allowlist_wins_over_wifi_pause() {
        let decision = decide(FirewallSettings::new(true, true, 0), NetworkKind::Wifi);
        assert_eq!(decision.state, FirewallState::Off);
    }

    #[test]
    fn network_kind_index_round_trip() {
        assert_eq!(NetworkKind::from_index(0), NetworkKind::None);
        assert_eq!(NetworkKind::from_index(1), NetworkKind::Wifi);
        assert_eq!(NetworkKind::from_index(2), NetworkKind::Cellular);
        assert_eq!(NetworkKind::from_index(3), NetworkKind::Other);
        assert_eq!(NetworkKind::from_index(99), NetworkKind::None);
        assert_eq!(NetworkKind::Wifi.as_str(), "wifi");
        assert!(NetworkKind::Wifi.is_wifi());
        assert!(!NetworkKind::Cellular.is_wifi());
    }

    #[test]
    fn state_labels_and_lines() {
        assert_eq!(FirewallState::Active.label_ko(), "차단 중");
        assert_eq!(FirewallState::PausedOnWifi.label_ko(), "와이파이 · 일시정지");
        assert!(!FirewallState::Starting.is_blocking());
        let line = starting().to_line();
        assert!(line.contains("state=starting"));
        assert!(line.contains("tunnel_needed=true"));
    }

    /// `to_line()` 은 `;` 로 이어진 **한 줄**이다. Kotlin 파서가 이 모양을 읽는다.
    /// (v2.0.2: `;` 로 나누지 못해 UI에 원문이 그대로 보이던 버그를 양쪽에서 고정한다)
    #[test]
    fn to_line_is_semicolon_separated_pairs() {
        let line = decide(FirewallSettings::new(true, false, 2), NetworkKind::Cellular).to_line();
        assert!(!line.contains('\n'));
        let pairs: Vec<(&str, &str)> = line
            .split(';')
            .map(|pair| pair.split_once('=').expect("key=value"))
            .collect();
        assert_eq!(
            pairs,
            vec![
                ("state", "active"),
                ("tunnel_needed", "true"),
                ("state_label", "차단 중"),
                ("reason", "허용 앱만 데이터 사용"),
            ]
        );
    }
}
