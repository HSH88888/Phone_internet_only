# 한앱 데이터 · Phone_internet_only

폰의 **모바일 데이터 사용량을 세고**, **고른 앱 하나만 인터넷을 쓸 수 있게** 만드는 안드로이드 앱입니다.
루팅 없이, 안드로이드 기본 `VpnService` 만으로 동작합니다.

- Kotlin + Jetpack Compose (Material 3, 다크 테마)
- `minSdk 26` · `targetSdk 36` · `compileSdk 36`
- 패키지 `com.hsh.phoneinternet`

---

## 1. 무엇을 하나

### (1) 데이터 사용량 카운트

| 보여 주는 값 | 어디서 읽나 | 권한 |
| --- | --- | --- |
| 오늘 기기 전체 모바일 데이터 | `NetworkStatsManager.querySummaryForDevice` | 사용정보 접근 |
| 오늘 · 이번 달 **고른 앱** 사용량 | `NetworkStatsManager.queryDetailsForUid` | 사용정보 접근 |
| 이번 달 기기 전체 | `querySummaryForDevice` | 사용정보 접근 |
| 앱을 연 뒤 모바일 사용량 | `TrafficStats.getMobileRxBytes/TxBytes` | 없음(즉시 동작) |
| 앱을 연 뒤 앱 전체 통신량 | `TrafficStats.getUidRxBytes/TxBytes` | 없음 |

- 하루 한도(예: `1.5 GB`)를 정하면 진행 막대와 남은 양을 보여 줍니다. 한도의 80%에서 주의, 100%에서 초과로 색이 바뀝니다.
- 오늘/이번 달 구간은 **한국 시간 자정** 기준으로 계산하므로, 자정이 지나면 자동으로 새 날이 시작됩니다.
- `사용정보 접근` 권한이 없어도 앱을 연 뒤의 세션 카운트(`TrafficStats`)는 바로 동작합니다.

### (2) 앱 하나만 데이터 허용 (단일 앱 방화벽)

1. 허용할 앱을 **하나** 고릅니다(설치된 앱 목록에서 검색해서 선택).
2. `방화벽 켜기`를 누르면 시스템 VPN 확인 창이 한 번 뜨고, 허용하면 켜집니다.
3. 그때부터:
   - 고른 앱 → 정상적으로 모바일 데이터·Wi-Fi 사용
   - **나머지 모든 앱 → 인터넷 차단**
4. 알림의 `차단 중지` 버튼이나 앱 화면에서 바로 끌 수 있습니다.

`Wi-Fi에 연결되면 잠시 멈춤`을 켜 두면 집·회사 Wi-Fi에서는 차단하지 않고, 모바일 데이터에서만 차단합니다.

---

## 2. 화면

- **상태 카드** — 꺼짐 / 연결 준비 중 / 차단 중 / Wi-Fi라 잠시 멈춤, 허용된 앱 1개, 켜기·끄기 버튼
- **사용량 카드** — 오늘 기기 전체, 앱별 오늘·이번 달, 앱을 연 뒤 세션
- **하루 한도 카드** — MB/GB 입력, 진행 막대, 남은 양
- **준비 상태 카드** — VPN 권한 / 사용정보 접근 / 알림 권한 체크리스트
- **앱 고르기 화면** — 이름·패키지명 검색, 라디오 단일 선택

폴드(펼친 화면·커버 화면)와 일반 폰 모두에서 내용 폭을 640dp 로 제한해 읽기 좋게 배치합니다.

---

## 3. 권한

| 권한 | 왜 필요한가 | 어떻게 허용하나 |
| --- | --- | --- |
| `PACKAGE_USAGE_STATS` | 앱별 데이터 사용량 읽기 | 앱의 `사용정보 접근 허용하기` → 설정 → **사용 정보 액세스**에서 이 앱 켜기 |
| VPN (`BIND_VPN_SERVICE`) | 로컬 VPN 방화벽 | `방화벽 켜기` → 시스템 확인 창에서 **확인** |
| `POST_NOTIFICATIONS` | 차단 중 상태 알림 | 앱의 `허용` 버튼 (안드로이드 13 이상) |
| `QUERY_ALL_PACKAGES` | 앱 목록에 모든 앱 표시 | 설치 시 자동(일반 권한) |

> `PACKAGE_USAGE_STATS` 는 설정 화면에서만 켤 수 있는 특수 권한입니다. 앱이 대신 켜 줄 수 없습니다.

---

## 4. 설치 · 빌드

### APK 설치

- 빌드해 둔 APK: `한앱-데이터-v1.0.0-debug.apk` (debug 서명 · `com.hsh.phoneinternet` v1.0.0 · minSdk 26)
- 폰에서 설치할 때는 **출처를 알 수 없는 앱 설치**를 허용해 주세요.
- 직접 빌드하려면 아래를 보세요.

### 직접 빌드

```bash
# JDK 17, Android SDK(platform 36 · build-tools 36.0.0) 필요
./gradlew testDebugUnitTest   # 단위 테스트 29개
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

`testDebugUnitTest` 29개 전부 통과, `assembleDebug` 성공을 확인했습니다(JDK 17 · Android SDK 36 · build-tools 36.0.0 · Gradle 9.1.0).

> GitHub Actions 워크플로(`.github/workflows/build.yml`)는 아직 저장소에 올리지 못했습니다.
> 연결된 GitHub 앱에 `workflows` 권한이 없어 푸시가 거부되기 때문입니다. 필요하면 같은 세 단계를
> 워크플로에 넣으면 됩니다 — 체크아웃 → JDK 17 → Android SDK 36 설치 → `./gradlew testDebugUnitTest assembleDebug` → APK 아티팩트 업로드.

---

## 5. 동작 원리

### 사용량

- `NetworkStatsManager` 는 안드로이드가 통신사·앱별로 쌓아 두는 트래픽 원장입니다. `TYPE_MOBILE` 로 조회하면 Wi-Fi 는 빠지고 모바일 데이터만 나옵니다.
- 버킷에는 `STATE_ALL` / `STATE_DEFAULT` / `STATE_FOREGROUND` 가 섞여 올 수 있습니다. 셋을 다 더하면 같은 트래픽을 두 번 세게 되므로, **가장 넓은 범위 하나만** 골라 더합니다(`UsageMath.totalBytes`).
- `TrafficStats` 는 부팅 이후 누적값만 줍니다. 그래서 "앱을 연 뒤" 값은 화면을 열 때의 값을 기준점으로 잡고 빼서 보여 줍니다(`UsageMath.delta`). 카운터가 0부터 다시 쌓이면(재부팅) 현재 값을 그대로 씁니다.

### 방화벽

```
[허용 앱]  ────────────────▶ 실제 인터넷 (모바일/Wi-Fi)
[나머지 앱] ─▶ TUN 10.88.0.2 ─▶ (읽고 버림) ─▶ 나감
```

1. `VpnService.Builder` 로 TUN 주소 `10.88.0.2/32` 를 만들고 `0.0.0.0/0`, `::/0` 를 이 터널로 끌어옵니다(IPv6 는 기기에 따라 실패할 수 있어 따로 감쌉니다).
2. `addDisallowedApplication(허용앱)` 으로 **허용 앱만 터널에서 제외**합니다 → 허용 앱은 VPN 을 거치지 않고 진짜 인터넷으로 나갑니다.
3. 나머지 앱의 패킷은 TUN 으로 들어오고, 서비스는 그 패킷을 **읽어서 그냥 버립니다**. DNS 질의도 같이 버려지므로 사실상 인터넷이 막힙니다.
4. 패킷을 되돌려 주지 않으므로 CPU·배터리 사용이 매우 적습니다. 터널 읽기는 `poll(2)` 500ms 대기로 돌아 유휴 시 잠들어 있습니다.
5. 포그라운드 서비스(`specialUse`)로 돌아 시스템이 잘 죽이지 않으며, 알림에서 바로 끌 수 있습니다.
6. `ConnectivityManager` 콜백으로 Wi-Fi 연결/해제를 감지해 `Wi-Fi에서는 멈춤` 설정을 즉시 반영합니다.

---

## 6. 한계 (꼭 읽어 주세요)

- **Wi-Fi 는 막지 않습니다.** 요청하신 "데이터"를 모바일 데이터로 해석해, VPN 라우팅은 모바일에서만 의미 있게 동작하도록 했습니다. Wi-Fi 까지 막으려면 `Wi-Fi에서도 차단` 옵션을 추가하면 됩니다.
- **다른 VPN 앱과 동시에 켤 수 없습니다.** 안드로이드는 VPN 을 하나만 허용합니다. 켜면 상대가 꺼지거나 이 앱이 꺼집니다.
- **`TrafficStats` 의 앱별 값은 모바일+Wi-Fi 합계**입니다. 안드로이드 API 가 앱별 모바일 전용 누적값을 주지 않습니다. 모바일만 보려면 `NetworkStatsManager` 값(오늘·이번 달)을 보세요.
- **제조사·통신사에 따라 `NetworkStatsManager` 값이 비거나 0 으로 올 수 있습니다.** 권한이 있어도 기기가 원장을 안 쌓는 경우가 있습니다. 그때는 화면에 `-` 로 표시됩니다.
- **한도는 알림이 아니라 표시**입니다. 한도를 넘어도 자동으로 차단하지 않습니다.
- 시스템 앱·다른 VPN·일부 보안 앱은 터널을 우회할 수 있습니다. 방화벽은 "일반 앱의 인터넷"을 막는 용도입니다.
- 재부팅 후 방화벽은 자동으로 켜지지 않습니다(켜려면 앱을 열어 다시 켜면 됩니다). `Always-on VPN` 으로 등록하면 시스템이 대신 켜 줄 수 있습니다.

---

## 7. 코드 구조

```
app/src/main/java/com/hsh/phoneinternet/
├── MainActivity.kt                 # Compose 진입점, VPN·알림·사용정보 권한 요청
├── core/                           # 안드로이드에 기대지 않는 순수 계산(단위 테스트 대상)
│   ├── Bytes.kt                    #   바이트 → KB/MB/GB 문자열
│   ├── UsageMath.kt                #   세션 차이, NetworkStats 버킷 합산, 자정 구간
│   ├── CapMath.kt                  #   하루 한도 파싱·비율·경고 단계
│   ├── FirewallPolicy.kt           #   방화벽 상태 판단 규칙
│   └── AppFilter.kt                #   앱 검색
├── data/
│   ├── SettingsStore.kt            # SharedPreferences(허용 앱·설정·서비스 상태)
│   ├── UsageStatsRepository.kt     # NetworkStatsManager + TrafficStats
│   └── InstalledAppsRepository.kt  # 설치 앱 목록·아이콘
├── vpn/
│   └── SingleAppVpnService.kt      # 로컬 VPN 방화벽(포그라운드 서비스)
└── ui/
    ├── MainViewModel.kt            # 상태(StateFlow)와 동작
    ├── HomeScreen.kt               # 메인 화면 + 앱 고르기 화면
    └── theme/Theme.kt              # 다크 테마
```

### 테스트

`./gradlew testDebugUnitTest` 로 아래를 검증합니다.

- `BytesTest` — 0/음수, B·KB·MB·GB 경계, 소수 자릿수, 입력칸 숫자
- `UsageMathTest` — 세션 차이, 카운터 리셋, 버킷 이중 계산 방지, 한국 시간 자정·월초
- `CapMathTest` — MB/GB 입력 파싱, 0·오류 입력, 비율 클램프, 주의/초과 단계, 남은 양
- `AppFilterTest` — 한글·영문 대소문자·패키지명 검색
- `FirewallPolicyTest` — 꺼짐/준비 중/차단 중/Wi-Fi 멈춤, Wi-Fi 판단, 허용 앱 교체, 켤 수 있는 조건

---

## 8. 라이선스

개인용 프로젝트입니다. 자유롭게 쓰세요.
