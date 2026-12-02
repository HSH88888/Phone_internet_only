//! 여러 앱을 동시에 허용하는 허용 목록(allowlist) 관리.
//!
//! 사용자가 체크한 앱들의 패키지 이름을 정렬된 집합(`BTreeSet`)으로 들고 있으면서
//! 추가/삭제/토글/전체삭제, 패키지 이름 검증, 직렬화(CSV)를 담당한다.
//! 정렬 순서가 항상 같기 때문에 Android가 "지금 터널이 어떤 목록으로 만들어졌는지"를
//! 비교할 때 그대로 쓸 수 있다(순서가 달라 불필요하게 터널을 다시 만들지 않는다).

use std::collections::BTreeSet;

/// 허용 목록.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Allowlist {
    apps: BTreeSet<String>,
}

impl Allowlist {
    pub fn new() -> Self {
        Self {
            apps: BTreeSet::new(),
        }
    }

    /// 패키지를 허용 목록에 넣는다. 새로 들어갔으면 `true`.
    pub fn add(&mut self, package: &str) -> bool {
        let name = package.trim();
        if !is_valid_package_name(name) {
            return false;
        }
        self.apps.insert(name.to_string())
    }

    /// 허용 목록에서 뺀다. 실제로 있었으면 `true`.
    pub fn remove(&mut self, package: &str) -> bool {
        let name = package.trim();
        self.apps.remove(name)
    }

    /// 있으면 빼고 없으면 넣는다. 반환값은 "지금 허용 상태인가".
    pub fn toggle(&mut self, package: &str) -> bool {
        let name = package.trim();
        if self.apps.contains(name) {
            self.apps.remove(name);
            false
        } else if is_valid_package_name(name) {
            self.apps.insert(name.to_string());
            true
        } else {
            false
        }
    }

    pub fn clear(&mut self) {
        self.apps.clear();
    }

    pub fn contains(&self, package: &str) -> bool {
        self.apps.contains(package.trim())
    }

    pub fn len(&self) -> usize {
        self.apps.len()
    }

    pub fn is_empty(&self) -> bool {
        self.apps.is_empty()
    }

    /// 정렬된 패키지 이름들(사본).
    pub fn sorted(&self) -> Vec<String> {
        self.apps.iter().cloned().collect()
    }

    /// `com.a,com.b` 형태로 직렬화.
    pub fn to_csv(&self) -> String {
        self.apps
            .iter()
            .map(|s| s.as_str())
            .collect::<Vec<_>>()
            .join(",")
    }

    /// CSV에서 복원. 잘못된 이름은 조용히 건너뛴다.
    pub fn from_csv(csv: &str) -> Self {
        let mut list = Self::new();
        for part in csv.split(',') {
            let name = part.trim();
            if !name.is_empty() {
                list.add(name);
            }
        }
        list
    }

    /// Android `VpnService.Builder.addDisallowedApplication`에 넘길 정렬된 배열.
    pub fn disallowed_packages(&self) -> Vec<String> {
        self.sorted()
    }
}

/// 자바 패키지 이름 형식인지 검사한다.
///
/// - Android 앱 패키지(applicationId)는 점이 최소 하나 있어야 한다.
/// - 점(`.`)으로 나뉜 각 조각은 비어 있으면 안 된다.
/// - 각 조각은 영문/숫자/밑줄만 쓰고, 숫자로 시작할 수 없다.
/// - 전체 길이는 1..=255.
pub fn is_valid_package_name(name: &str) -> bool {
    if name.is_empty() || name.len() > 255 || !name.contains('.') {
        return false;
    }
    if name.starts_with('.') || name.ends_with('.') || name.contains("..") {
        return false;
    }
    name.split('.').all(|segment| {
        !segment.is_empty()
            && !segment.chars().next().map(|c| c.is_ascii_digit()).unwrap_or(true)
            && segment
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || c == '_')
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn add_multiple_apps_keeps_them_sorted() {
        let mut list = Allowlist::new();
        assert!(list.add("com.kakao.talk"));
        assert!(list.add("com.pickle.android"));
        assert!(list.add("com.android.chrome"));
        assert_eq!(list.len(), 3);
        assert_eq!(
            list.sorted(),
            vec![
                "com.android.chrome".to_string(),
                "com.kakao.talk".to_string(),
                "com.pickle.android".to_string()
            ]
        );
    }

    #[test]
    fn duplicate_add_is_noop() {
        let mut list = Allowlist::new();
        assert!(list.add("com.kakao.talk"));
        assert!(!list.add("com.kakao.talk"));
        assert_eq!(list.len(), 1);
    }

    #[test]
    fn remove_and_toggle() {
        let mut list = Allowlist::new();
        list.add("com.kakao.talk");
        assert!(list.remove("com.kakao.talk"));
        assert!(!list.remove("com.kakao.talk"));

        assert!(list.toggle("com.naver.line"));
        assert!(list.contains("com.naver.line"));
        assert!(!list.toggle("com.naver.line"));
        assert!(!list.contains("com.naver.line"));
    }

    #[test]
    fn toggle_rejects_invalid_name() {
        let mut list = Allowlist::new();
        assert!(!list.toggle("not a package"));
        assert!(list.is_empty());
    }

    #[test]
    fn clear_empties_everything() {
        let mut list = Allowlist::new();
        list.add("com.a.b");
        list.add("com.c.d");
        list.clear();
        assert!(list.is_empty());
    }

    #[test]
    fn csv_round_trip() {
        let mut list = Allowlist::new();
        list.add("com.kakao.talk");
        list.add("com.pickle.android");
        let csv = list.to_csv();
        assert_eq!(csv, "com.kakao.talk,com.pickle.android");
        let restored = Allowlist::from_csv(&csv);
        assert_eq!(restored, list);
        assert_eq!(Allowlist::from_csv(" , ,"), Allowlist::new());
    }

    #[test]
    fn package_validation() {
        assert!(is_valid_package_name("com.hsh.phoneinternet"));
        assert!(is_valid_package_name("a.b"));
        assert!(is_valid_package_name("com.android.chrome_2"));
        assert!(!is_valid_package_name(""));
        assert!(!is_valid_package_name("com"));
        assert!(!is_valid_package_name("com..b"));
        assert!(!is_valid_package_name(".com.b"));
        assert!(!is_valid_package_name("com.b."));
        assert!(!is_valid_package_name("com.2b"));
        assert!(!is_valid_package_name("com.b-c"));
        assert!(!is_valid_package_name("com.b c"));
    }

    #[test]
    fn invalid_names_are_ignored_on_add() {
        let mut list = Allowlist::new();
        assert!(!list.add("com.b-c"));
        assert!(!list.add("   "));
        assert!(list.is_empty());
    }

    #[test]
    fn trim_is_applied() {
        let mut list = Allowlist::new();
        assert!(list.add("  com.kakao.talk  "));
        assert!(list.contains("com.kakao.talk"));
    }

    #[test]
    fn disallowed_packages_matches_sorted_list() {
        let mut list = Allowlist::new();
        list.add("com.z.app");
        list.add("com.a.app");
        assert_eq!(
            list.disallowed_packages(),
            vec!["com.a.app".to_string(), "com.z.app".to_string()]
        );
    }
}
