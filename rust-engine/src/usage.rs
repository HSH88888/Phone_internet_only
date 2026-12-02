//! 데이터 사용량과 한도 계산.
//!
//! 사용자가 고르는 한도는 두 가지 기준을 가진다.
//! - [`CapPeriod::Monthly`] (기본값, "한 달"): 이번 달 모바일 사용량과 비교한다.
//! - [`CapPeriod::Daily`] ("하루"): 오늘 모바일 사용량과 비교한다.
//!
//! 금액(용량)은 MB 또는 GB로 넣을 수 있고, 내부 계산은 바이트로 한다.
//! 1 MB = 1,000,000 B, 1 GB = 1,000,000,000 B (통신사 요금 기준과 같은 10진 단위).

/// 10진 단위 바이트 수.
pub const BYTES_PER_KB: u64 = 1_000;
pub const BYTES_PER_MB: u64 = 1_000_000;
pub const BYTES_PER_GB: u64 = 1_000_000_000;

/// 한도 기준.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CapPeriod {
    /// 한 달 기준 (기본)
    Monthly,
    /// 하루 기준
    Daily,
}

impl CapPeriod {
    pub fn as_str(self) -> &'static str {
        match self {
            CapPeriod::Monthly => "monthly",
            CapPeriod::Daily => "daily",
        }
    }

    pub fn label_ko(self) -> &'static str {
        match self {
            CapPeriod::Monthly => "한 달",
            CapPeriod::Daily => "하루",
        }
    }

    /// `monthly`/`month`/`m`, `daily`/`day`/`d` 를 받아들인다.
    pub fn parse(text: &str) -> Option<Self> {
        match text.trim().to_ascii_lowercase().as_str() {
            "monthly" | "month" | "m" | "한달" | "월간" => Some(CapPeriod::Monthly),
            "daily" | "day" | "d" | "하루" | "일간" => Some(CapPeriod::Daily),
            _ => None,
        }
    }

    pub fn from_index(index: i32) -> Self {
        match index {
            1 => CapPeriod::Daily,
            _ => CapPeriod::Monthly,
        }
    }

    pub fn index(self) -> i32 {
        match self {
            CapPeriod::Monthly => 0,
            CapPeriod::Daily => 1,
        }
    }
}

/// 용량 단위.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CapUnit {
    Mb,
    Gb,
}

impl CapUnit {
    pub fn as_str(self) -> &'static str {
        match self {
            CapUnit::Mb => "mb",
            CapUnit::Gb => "gb",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            CapUnit::Mb => "MB",
            CapUnit::Gb => "GB",
        }
    }

    pub fn bytes_per_unit(self) -> u64 {
        match self {
            CapUnit::Mb => BYTES_PER_MB,
            CapUnit::Gb => BYTES_PER_GB,
        }
    }

    pub fn parse(text: &str) -> Option<Self> {
        match text.trim().to_ascii_lowercase().as_str() {
            "mb" | "m" | "메가" | "메가바이트" => Some(CapUnit::Mb),
            "gb" | "g" | "기가" | "기가바이트" => Some(CapUnit::Gb),
            _ => None,
        }
    }

    pub fn from_index(index: i32) -> Self {
        match index {
            1 => CapUnit::Gb,
            _ => CapUnit::Mb,
        }
    }

    pub fn index(self) -> i32 {
        match self {
            CapUnit::Mb => 0,
            CapUnit::Gb => 1,
        }
    }

    /// 다른 단위로 환산한 값.
    pub fn convert(self, amount: f64, to: CapUnit) -> f64 {
        amount * (self.bytes_per_unit() as f64) / (to.bytes_per_unit() as f64)
    }
}

/// 사용자가 정한 데이터 한도.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct DataCap {
    pub period: CapPeriod,
    pub amount: f64,
    pub unit: CapUnit,
}

/// 1 PB를 넘는 값은 오타로 본다(입력 실수 방지).
pub const MAX_CAP_GB: f64 = 1_024.0 * 1_024.0;

impl DataCap {
    /// 값을 검증해서 한도를 만든다. 0 이하/NaN/무한대/너무 큰 값은 `None`.
    pub fn new(period: CapPeriod, amount: f64, unit: CapUnit) -> Option<Self> {
        if !amount.is_finite() || amount <= 0.0 {
            return None;
        }
        let gb = unit.convert(amount, CapUnit::Gb);
        if gb > MAX_CAP_GB {
            return None;
        }
        Some(Self {
            period,
            amount,
            unit,
        })
    }

    pub fn limit_bytes(self) -> u64 {
        let bytes = self.amount * self.unit.bytes_per_unit() as f64;
        if bytes.is_finite() && bytes > 0.0 {
            bytes.round() as u64
        } else {
            0
        }
    }

    pub fn amount_in(self, unit: CapUnit) -> f64 {
        self.unit.convert(self.amount, unit)
    }

    /// "한 달 5 GB" 같은 표시용 문자열.
    pub fn describe_ko(self) -> String {
        format!(
            "{} {} {}",
            self.period.label_ko(),
            format_amount(self.amount),
            self.unit.label()
        )
    }

    /// JNI로 넘기는 한 줄 요약.
    pub fn to_line(self) -> String {
        format!(
            "period={};amount={};unit={};limit_bytes={};label={}",
            self.period.as_str(),
            format_amount(self.amount),
            self.unit.as_str(),
            self.limit_bytes(),
            self.describe_ko()
        )
    }

    /// `period`, `amount`, `unit` 문자열을 그대로 받아 한도를 만든다.
    pub fn parse(period: &str, amount: f64, unit: &str) -> Option<Self> {
        let period = CapPeriod::parse(period)?;
        let unit = CapUnit::parse(unit)?;
        Self::new(period, amount, unit)
    }
}

/// 기본 한도: 한 달 5 GB.
pub const DEFAULT_CAP: DataCap = DataCap {
    period: CapPeriod::Monthly,
    amount: 5.0,
    unit: CapUnit::Gb,
};

/// 사용량 스냅숏(바이트).
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct UsageSnapshot {
    /// 오늘 모바일 사용량
    pub today_bytes: u64,
    /// 이번 달 모바일 사용량
    pub month_bytes: u64,
    /// 이번 세션(엔진이 켜진 뒤) 사용량
    pub session_bytes: u64,
    /// 허용한 앱들이 오늘 쓴 양(참고용)
    pub allowed_today_bytes: u64,
}

impl UsageSnapshot {
    pub fn new(today_bytes: u64, month_bytes: u64, session_bytes: u64) -> Self {
        Self {
            today_bytes,
            month_bytes,
            session_bytes,
            allowed_today_bytes: 0,
        }
    }

    pub fn with_allowed(mut self, allowed_today_bytes: u64) -> Self {
        self.allowed_today_bytes = allowed_today_bytes;
        self
    }
}

/// 한도 대비 상태.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CapLevel {
    /// 한도를 정하지 않음
    Unset,
    /// 70% 미만
    Ok,
    /// 70% 이상 90% 미만
    Warning,
    /// 90% 이상 100% 미만
    Critical,
    /// 100% 이상
    Exceeded,
}

impl CapLevel {
    pub fn as_str(self) -> &'static str {
        match self {
            CapLevel::Unset => "unset",
            CapLevel::Ok => "ok",
            CapLevel::Warning => "warning",
            CapLevel::Critical => "critical",
            CapLevel::Exceeded => "exceeded",
        }
    }

    pub fn label_ko(self) -> &'static str {
        match self {
            CapLevel::Unset => "한도 없음",
            CapLevel::Ok => "여유",
            CapLevel::Warning => "주의",
            CapLevel::Critical => "거의 다 씀",
            CapLevel::Exceeded => "한도 초과",
        }
    }

    pub fn from_percent(percent: f64) -> Self {
        if percent.is_nan() {
            CapLevel::Unset
        } else if percent >= 100.0 {
            CapLevel::Exceeded
        } else if percent >= 90.0 {
            CapLevel::Critical
        } else if percent >= 70.0 {
            CapLevel::Warning
        } else {
            CapLevel::Ok
        }
    }
}

/// 한도 평가 결과.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct CapStatus {
    pub cap: Option<DataCap>,
    pub period: CapPeriod,
    /// 이 기준에서 "쓴 양"(월간이면 이번 달, 일간이면 오늘)
    pub used_bytes: u64,
    pub limit_bytes: u64,
    pub remaining_bytes: u64,
    pub percent: f64,
    pub level: CapLevel,
    pub days_in_month: u32,
    pub day_of_month: u32,
    pub days_left: u32,
    /// 이번 달 한도를 날짜로 나눈 하루 권장량(월간) 또는 하루 한도(일간)
    pub suggested_daily_bytes: u64,
    /// 남은 양을 남은 날짜로 나눈 하루 허용량
    pub allowed_per_day_bytes: u64,
    /// 지금까지의 하루 평균 사용량(월간) 또는 오늘 사용량(일간)
    pub daily_average_bytes: u64,
}

impl CapStatus {
    /// 한도를 정하지 않았을 때의 상태(사용량만 표시).
    pub fn without_cap(snapshot: &UsageSnapshot, year: i32, month: u32, day: u32) -> Self {
        let days = days_in_month(year, month);
        let day = day.clamp(1, days);
        Self {
            cap: None,
            period: CapPeriod::Monthly,
            used_bytes: snapshot.month_bytes,
            limit_bytes: 0,
            remaining_bytes: 0,
            percent: 0.0,
            level: CapLevel::Unset,
            days_in_month: days,
            day_of_month: day,
            days_left: days.saturating_sub(day) + 1,
            suggested_daily_bytes: 0,
            allowed_per_day_bytes: 0,
            daily_average_bytes: snapshot.month_bytes / day as u64,
        }
    }

    /// 한도를 사용량과 비교해 평가한다.
    ///
    /// - 월간(기본): `snapshot.month_bytes` 와 비교
    /// - 일간: `snapshot.today_bytes` 와 비교
    pub fn evaluate(cap: Option<DataCap>, snapshot: &UsageSnapshot, year: i32, month: u32, day: u32) -> Self {
        let cap = match cap {
            Some(cap) => cap,
            None => return Self::without_cap(snapshot, year, month, day),
        };
        let days = days_in_month(year, month);
        let day = day.clamp(1, days);
        let days_left = days.saturating_sub(day) + 1;

        let used_bytes = match cap.period {
            CapPeriod::Monthly => snapshot.month_bytes,
            CapPeriod::Daily => snapshot.today_bytes,
        };
        let limit_bytes = cap.limit_bytes();
        let remaining_bytes = limit_bytes.saturating_sub(used_bytes);
        let percent = if limit_bytes == 0 {
            0.0
        } else {
            used_bytes as f64 * 100.0 / limit_bytes as f64
        };
        let level = CapLevel::from_percent(percent);

        let (suggested_daily_bytes, allowed_per_day_bytes, daily_average_bytes) = match cap.period {
            CapPeriod::Monthly => (
                limit_bytes / days as u64,
                remaining_bytes / days_left as u64,
                used_bytes / day as u64,
            ),
            CapPeriod::Daily => (limit_bytes, remaining_bytes, used_bytes),
        };

        Self {
            cap: Some(cap),
            period: cap.period,
            used_bytes,
            limit_bytes,
            remaining_bytes,
            percent,
            level,
            days_in_month: days,
            day_of_month: day,
            days_left,
            suggested_daily_bytes,
            allowed_per_day_bytes,
            daily_average_bytes,
        }
    }

    pub fn is_over(self) -> bool {
        matches!(self.level, CapLevel::Exceeded)
    }

    /// Android가 `key=value` 줄로 읽는 요약.
    pub fn to_lines(self) -> String {
        let mut out = String::new();
        out.push_str(&format!(
            "period={}\n",
            match self.cap {
                Some(cap) => cap.period.as_str(),
                None => "none",
            }
        ));
        out.push_str(&format!("used_bytes={}\n", self.used_bytes));
        out.push_str(&format!("limit_bytes={}\n", self.limit_bytes));
        out.push_str(&format!("remaining_bytes={}\n", self.remaining_bytes));
        out.push_str(&format!("percent={:.2}\n", self.percent));
        out.push_str(&format!("level={}\n", self.level.as_str()));
        out.push_str(&format!("level_label={}\n", self.level.label_ko()));
        out.push_str(&format!("days_in_month={}\n", self.days_in_month));
        out.push_str(&format!("day_of_month={}\n", self.day_of_month));
        out.push_str(&format!("days_left={}\n", self.days_left));
        out.push_str(&format!(
            "suggested_daily_bytes={}\n",
            self.suggested_daily_bytes
        ));
        out.push_str(&format!(
            "allowed_per_day_bytes={}\n",
            self.allowed_per_day_bytes
        ));
        out.push_str(&format!(
            "daily_average_bytes={}\n",
            self.daily_average_bytes
        ));
        out.push_str(&format!("used_human={}\n", format_bytes(self.used_bytes)));
        out.push_str(&format!("limit_human={}\n", format_bytes(self.limit_bytes)));
        out.push_str(&format!(
            "remaining_human={}\n",
            format_bytes(self.remaining_bytes)
        ));
        out.push_str(&format!(
            "suggested_daily_human={}\n",
            format_bytes(self.suggested_daily_bytes)
        ));
        out.push_str(&format!(
            "allowed_per_day_human={}\n",
            format_bytes(self.allowed_per_day_bytes)
        ));
        out.push_str(&format!(
            "cap_label={}\n",
            self.cap.map(|c| c.describe_ko()).unwrap_or_else(|| "없음".into())
        ));
        out
    }
}

/// 그 달의 일 수.
pub fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 if is_leap_year(year) => 29,
        2 => 28,
        _ => 30,
    }
}

pub fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

/// 바이트를 사람이 읽기 쉬운 문자열로 (10진 단위).
pub fn format_bytes(bytes: u64) -> String {
    const UNITS: [&str; 5] = ["B", "KB", "MB", "GB", "TB"];
    if bytes < BYTES_PER_KB {
        return format!("{} B", bytes);
    }
    let mut value = bytes as f64;
    let mut index = 0;
    while value >= 1000.0 && index < UNITS.len() - 1 {
        value /= 1000.0;
        index += 1;
    }
    if value >= 100.0 {
        format!("{:.0} {}", value, UNITS[index])
    } else {
        format!("{:.1} {}", value, UNITS[index])
    }
}

/// 용량 숫자를 표시용으로 (정수면 소수점 없이).
pub fn format_amount(amount: f64) -> String {
    if !amount.is_finite() {
        return "0".into();
    }
    if (amount.fract()).abs() < f64::EPSILON {
        format!("{}", amount.round() as i64)
    } else {
        let text = format!("{:.3}", amount);
        text.trim_end_matches('0').trim_end_matches('.').to_string()
    }
}

/// 사용자가 입력한 글자("500", "1.5", "5 GB", "1,000")를 숫자로.
pub fn parse_amount_input(text: &str) -> Option<f64> {
    let cleaned: String = text
        .chars()
        .filter(|c| !c.is_whitespace() && *c != ',')
        .filter(|c| !matches!(c, 'M' | 'm' | 'G' | 'g' | 'B' | 'b' | 'K' | 'k'))
        .collect();
    if cleaned.is_empty() {
        return None;
    }
    let value: f64 = cleaned.parse().ok()?;
    if !value.is_finite() || value <= 0.0 {
        return None;
    }
    Some(value)
}

/// 기준/단위/입력 글자를 한 번에 처리한다.
pub fn parse_cap_input(period: &str, amount_text: &str, unit: &str) -> Option<DataCap> {
    let period = CapPeriod::parse(period)?;
    let unit = CapUnit::parse(unit)?;
    let amount = parse_amount_input(amount_text)?;
    DataCap::new(period, amount, unit)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn snapshot(today: u64, month: u64) -> UsageSnapshot {
        UsageSnapshot::new(today, month, 0)
    }

    #[test]
    fn mb_gb_conversion_is_decimal() {
        assert_eq!(CapUnit::Mb.bytes_per_unit(), 1_000_000);
        assert_eq!(CapUnit::Gb.bytes_per_unit(), 1_000_000_000);
        assert_eq!(CapUnit::Gb.convert(1.0, CapUnit::Mb), 1_000.0);
        assert_eq!(CapUnit::Mb.convert(500.0, CapUnit::Gb), 0.5);
        assert_eq!(CapUnit::Mb.convert(1_500.0, CapUnit::Gb), 1.5);
    }

    #[test]
    fn cap_limit_bytes_by_unit() {
        let cap = DataCap::new(CapPeriod::Monthly, 500.0, CapUnit::Mb).unwrap();
        assert_eq!(cap.limit_bytes(), 500_000_000);
        let cap = DataCap::new(CapPeriod::Daily, 1.5, CapUnit::Gb).unwrap();
        assert_eq!(cap.limit_bytes(), 1_500_000_000);
        assert_eq!(cap.amount_in(CapUnit::Mb), 1_500.0);
    }

    #[test]
    fn cap_rejects_bad_values() {
        assert!(DataCap::new(CapPeriod::Daily, 0.0, CapUnit::Gb).is_none());
        assert!(DataCap::new(CapPeriod::Daily, -1.0, CapUnit::Gb).is_none());
        assert!(DataCap::new(CapPeriod::Daily, f64::NAN, CapUnit::Gb).is_none());
        assert!(DataCap::new(CapPeriod::Daily, f64::INFINITY, CapUnit::Gb).is_none());
        assert!(DataCap::new(CapPeriod::Daily, 2_000_000.0, CapUnit::Gb).is_none());
    }

    #[test]
    fn monthly_cap_uses_month_usage() {
        // 한 달 5 GB, 이번 달 3.2 GB 사용, 12월 10일
        let cap = DataCap::new(CapPeriod::Monthly, 5.0, CapUnit::Gb).unwrap();
        let status = CapStatus::evaluate(Some(cap), &snapshot(200_000_000, 3_200_000_000), 2026, 12, 10);

        assert_eq!(status.used_bytes, 3_200_000_000);
        assert_eq!(status.limit_bytes, 5_000_000_000);
        assert_eq!(status.remaining_bytes, 1_800_000_000);
        assert!((status.percent - 64.0).abs() < 0.01);
        assert_eq!(status.level, CapLevel::Ok);
        assert_eq!(status.days_in_month, 31);
        assert_eq!(status.days_left, 22);
        // 하루 권장량 = 5 GB / 31일
        assert_eq!(status.suggested_daily_bytes, 5_000_000_000 / 31);
        // 남은 양을 남은 날로
        assert_eq!(status.allowed_per_day_bytes, 1_800_000_000 / 22);
        assert!(!status.is_over());
    }

    #[test]
    fn daily_cap_uses_today_usage() {
        // 하루 500 MB, 오늘 480 MB, 이번 달은 9 GB
        let cap = DataCap::new(CapPeriod::Daily, 500.0, CapUnit::Mb).unwrap();
        let status = CapStatus::evaluate(Some(cap), &snapshot(480_000_000, 9_000_000_000), 2026, 12, 10);

        assert_eq!(status.period, CapPeriod::Daily);
        assert_eq!(status.used_bytes, 480_000_000);
        assert_eq!(status.limit_bytes, 500_000_000);
        assert_eq!(status.remaining_bytes, 20_000_000);
        assert!((status.percent - 96.0).abs() < 0.01);
        assert_eq!(status.level, CapLevel::Critical);
        assert_eq!(status.suggested_daily_bytes, 500_000_000);
        assert_eq!(status.allowed_per_day_bytes, 20_000_000);
    }

    #[test]
    fn monthly_and_daily_differ_for_same_numbers() {
        let month_cap = DataCap::new(CapPeriod::Monthly, 1.0, CapUnit::Gb).unwrap();
        let day_cap = DataCap::new(CapPeriod::Daily, 1.0, CapUnit::Gb).unwrap();
        let snap = snapshot(100_000_000, 900_000_000);
        let month_status = CapStatus::evaluate(Some(month_cap), &snap, 2026, 12, 10);
        let day_status = CapStatus::evaluate(Some(day_cap), &snap, 2026, 12, 10);
        assert_eq!(month_status.percent.round(), 90.0);
        assert_eq!(day_status.percent.round(), 10.0);
        assert_eq!(month_status.level, CapLevel::Critical);
        assert_eq!(day_status.level, CapLevel::Ok);
    }

    #[test]
    fn exceeded_cap() {
        let cap = DataCap::new(CapPeriod::Daily, 100.0, CapUnit::Mb).unwrap();
        let status = CapStatus::evaluate(Some(cap), &snapshot(150_000_000, 0), 2026, 1, 2);
        assert!(status.is_over());
        assert_eq!(status.level, CapLevel::Exceeded);
        assert_eq!(status.remaining_bytes, 0);
        assert!((status.percent - 150.0).abs() < 0.01);
    }

    #[test]
    fn level_thresholds() {
        assert_eq!(CapLevel::from_percent(0.0), CapLevel::Ok);
        assert_eq!(CapLevel::from_percent(69.9), CapLevel::Ok);
        assert_eq!(CapLevel::from_percent(70.0), CapLevel::Warning);
        assert_eq!(CapLevel::from_percent(89.9), CapLevel::Warning);
        assert_eq!(CapLevel::from_percent(90.0), CapLevel::Critical);
        assert_eq!(CapLevel::from_percent(99.9), CapLevel::Critical);
        assert_eq!(CapLevel::from_percent(100.0), CapLevel::Exceeded);
    }

    #[test]
    fn without_cap_has_no_limit() {
        let status = CapStatus::evaluate(None, &snapshot(10, 20), 2026, 2, 3);
        assert_eq!(status.level, CapLevel::Unset);
        assert_eq!(status.limit_bytes, 0);
        assert_eq!(status.percent, 0.0);
        assert_eq!(status.days_in_month, 28);
    }

    #[test]
    fn leap_years_and_month_lengths() {
        assert!(is_leap_year(2024));
        assert!(!is_leap_year(1900));
        assert!(is_leap_year(2000));
        assert_eq!(days_in_month(2024, 2), 29);
        assert_eq!(days_in_month(2026, 2), 28);
        assert_eq!(days_in_month(2026, 4), 30);
        assert_eq!(days_in_month(2026, 12), 31);
    }

    #[test]
    fn day_index_is_clamped() {
        let cap = DataCap::new(CapPeriod::Monthly, 1.0, CapUnit::Gb).unwrap();
        let status = CapStatus::evaluate(Some(cap), &snapshot(0, 0), 2026, 2, 31);
        assert_eq!(status.day_of_month, 28);
        assert_eq!(status.days_left, 1);
    }

    #[test]
    fn formatting_bytes() {
        assert_eq!(format_bytes(0), "0 B");
        assert_eq!(format_bytes(999), "999 B");
        assert_eq!(format_bytes(1_500), "1.5 KB");
        assert_eq!(format_bytes(500_000_000), "500 MB");
        assert_eq!(format_bytes(1_500_000_000), "1.5 GB");
        assert_eq!(format_bytes(123_000_000_000), "123 GB");
        assert_eq!(format_bytes(2_000_000_000_000), "2.0 TB");
    }

    #[test]
    fn formatting_amounts() {
        assert_eq!(format_amount(5.0), "5");
        assert_eq!(format_amount(1.5), "1.5");
        assert_eq!(format_amount(0.25), "0.25");
        assert_eq!(format_amount(500.0), "500");
    }

    #[test]
    fn parses_user_input() {
        assert_eq!(parse_amount_input("500"), Some(500.0));
        assert_eq!(parse_amount_input(" 1.5 "), Some(1.5));
        assert_eq!(parse_amount_input("5GB"), Some(5.0));
        assert_eq!(parse_amount_input("1,000"), Some(1000.0));
        assert_eq!(parse_amount_input("700 mb"), Some(700.0));
        assert_eq!(parse_amount_input(""), None);
        assert_eq!(parse_amount_input("abc"), None);
        assert_eq!(parse_amount_input("0"), None);
        assert_eq!(parse_amount_input("-5"), None);
    }

    #[test]
    fn parse_cap_input_helper() {
        let cap = parse_cap_input("monthly", "1.5", "gb").unwrap();
        assert_eq!(cap.period, CapPeriod::Monthly);
        assert_eq!(cap.limit_bytes(), 1_500_000_000);

        let cap = parse_cap_input("daily", "500", "mb").unwrap();
        assert_eq!(cap.period, CapPeriod::Daily);
        assert_eq!(cap.limit_bytes(), 500_000_000);

        assert!(parse_cap_input("weekly", "500", "mb").is_none());
        assert!(parse_cap_input("daily", "0", "mb").is_none());
        assert!(parse_cap_input("daily", "500", "tb").is_none());
    }

    #[test]
    fn period_and_unit_parsing() {
        assert_eq!(CapPeriod::parse("monthly"), Some(CapPeriod::Monthly));
        assert_eq!(CapPeriod::parse("한달"), Some(CapPeriod::Monthly));
        assert_eq!(CapPeriod::parse("DAY"), Some(CapPeriod::Daily));
        assert_eq!(CapPeriod::parse("x"), None);
        assert_eq!(CapUnit::parse("GB"), Some(CapUnit::Gb));
        assert_eq!(CapUnit::parse("메가"), Some(CapUnit::Mb));
        assert_eq!(CapUnit::parse("tb"), None);
        assert_eq!(CapPeriod::from_index(CapPeriod::Daily.index()), CapPeriod::Daily);
        assert_eq!(CapUnit::from_index(CapUnit::Gb.index()), CapUnit::Gb);
    }

    #[test]
    fn cap_line_contains_everything_the_ui_needs() {
        let cap = DataCap::new(CapPeriod::Monthly, 5.0, CapUnit::Gb).unwrap();
        let line = cap.to_line();
        assert!(line.contains("period=monthly"));
        assert!(line.contains("amount=5"));
        assert!(line.contains("unit=gb"));
        assert!(line.contains("limit_bytes=5000000000"));
        assert!(line.contains("label=한 달 5 GB"));
    }

    #[test]
    fn status_lines_are_key_value_pairs() {
        let cap = DataCap::new(CapPeriod::Daily, 500.0, CapUnit::Mb).unwrap();
        let status = CapStatus::evaluate(Some(cap), &snapshot(250_000_000, 0), 2026, 12, 3);
        let lines = status.to_lines();
        assert!(lines.contains("period=daily\n"));
        assert!(lines.contains("used_bytes=250000000\n"));
        assert!(lines.contains("level=ok\n"));
        assert!(lines.contains("suggested_daily_human=500 MB\n"));
        assert!(lines.contains("cap_label=하루 500 MB\n"));
    }

    #[test]
    fn default_cap_is_monthly_5gb() {
        assert_eq!(DEFAULT_CAP.period, CapPeriod::Monthly);
        assert_eq!(DEFAULT_CAP.limit_bytes(), 5_000_000_000);
        assert_eq!(DEFAULT_CAP.describe_ko(), "한 달 5 GB");
    }
}
