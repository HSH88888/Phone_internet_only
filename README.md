# 한앱 데이터 v2.0.5 — 순수 러스트 엔진 + 최소 안드로이드 껍데기

휴대폰에서 **내가 고른 여러 앱만** 모바일 데이터를 쓰게 하고, 나머지 앱은 데이터를 막는 앱입니다.
데이터 한도를 **한 달 기준(기본)** 또는 **하루 기준**으로 정하고, **MB/GB** 로 용량을 고를 수 있으며,
지금까지 쓴 양과 남은 양을 보여 줍니다.

v2.0.0은 처음부터 다시 만든 버전이고, **v2.0.1**은 앱 하나만 골라도 그 앱이 인터넷을 쓸 수 있도록
**인터넷 유지용 최소 시스템 서비스 자동 허용**(기본 켜짐)을 더했으며, **v2.0.2**는 상태 표시·VPN 자동 복구·
모바일 데이터 꺼짐 안내를, **v2.0.3**은 **와이파이를 연결해도 차단이 풀리지 않던(그리고 와이파이가 끊겨도
다시 시작되지 않던) 네트워크 전환 감지**를 고친 버전입니다.
**v2.0.4**는 **허용 앱 목록에 새로 설치한 앱이 안 보이던 문제**를 고치고 **새로고침 버튼**을 더한 버전이고,
**v2.0.5**는 **위쪽 설정 카드가 화면 절반을 먹던 것을 슬림하게 줄여** 앱 목록이 한 화면에 10줄 가까이 보이게 한 버전입니다.

- **엔진은 100% 순수 러스트** (`rust-engine/`, 외부 크레이트 **0개**, `std`만 사용)
- **안드로이드 쪽은 OS가 요구하는 최소한의 껍데기** (`android/`, Kotlin + Jetpack Compose)

---

## 1. 구조

```
rust-engine/                 100% 순수 러스트 (Cargo.toml 의 [dependencies] 가 비어 있음)
  src/lib.rs                 모듈 묶음, 엔진 버전
  src/packet.rs              IPv4/IPv6 패킷 파서 + TUN fd 읽기/버리기 루프 + 최근 흐름 기록
  src/allowlist.rs           여러 앱 허용 목록(BTreeSet) 추가/삭제/토글/전체삭제/검증/직렬화
  src/usage.rs               한 달/하루 한도, MB/GB 환산, 사용률·상태·하루 권장량 계산
  src/state.rs               방화벽 상태 기계(Off / Starting / Active / PausedOnWifi)
  src/jni_bridge.rs          Android가 부르는 raw JNI C-ABI 함수 (jni 크레이트 없음)
  src/log.rs                 liblog(__android_log_write) 직접 호출
  build-android.sh           Android ABI 3종(.so) 빌드 → android/app/src/main/jniLibs

android/                     최소 껍데기 (Kotlin + Compose)
  app/src/main/java/com/hsh/phoneinternet/
    core/RustEngine.kt       JNI 선언 (엔진과 1:1)
    core/NativeCore.kt       안전한 호출 래퍼(엔진이 없어도 앱이 죽지 않음)
    core/CapModel.kt         한도 모델 + 입력 검증 + 미리보기 계산
    core/TunnelSync.kt       "터널을 다시 만들어야 하나" 판단(정렬된 집합 비교)
    core/EssentialSystemServices.kt  자동 허용할 시스템 연결 서비스 9개 목록
    core/KeyValue.kt         엔진의 key=value 결과·패킷 흐름 파싱
    data/SettingsStore.kt    설정 저장(허용 목록, 한도, 스위치)
    data/MobileData.kt       모바일 데이터 꺼짐 확인 + 설정 화면 열기 (v2.0.2)
    data/NetworkWatch.kt     회선 판별·터널 필요 여부 규칙, 순수 함수 (v2.0.3)
    data/NetworkInfoReader.kt  NetworkCapabilities → 회선 스냅숏 (VPN 제외) (v2.0.3)
    data/InstalledAppsRepository.kt  설치된 앱 목록
    data/AppListRules.kt     목록에 넣을 앱을 고르는 규칙, 순수 함수 (v2.0.4)
    data/UsageRepository.kt  NetworkStatsManager + TrafficStats 사용량
    vpn/AllowlistVpnService.kt  VpnService (핵심)
    ui/…                     Compose 화면
```

`android/app/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libphone_internet_core.so` 에
미리 빌드한 엔진이 들어 있어서, 안드로이드 스튜디오에서는 그대로 빌드하면 됩니다.

---

## 2. 동작 원리 (허용한 앱이 막히지 않는 이유)

```
사용자가 고른 앱  ── addDisallowedApplication ──▶ VPN을 우회해서 통신사 데이터 정상 사용
나머지 앱        ── TUN으로 유입 ──▶ 러스트 엔진이 읽고 그대로 버림(= 차단)
```

- VPN은 `addRoute("0.0.0.0", 0)` 로 모든 흐름을 받되, **허용한 앱은 VPN 밖으로 내보냅니다.**
- TUN으로 들어온 패킷은 "허용하지 않은 앱"의 것이므로 전달하지 않고 버립니다. 버리는 것이 곧 차단입니다.
- **`addAllowedApplication` 은 절대 쓰지 않습니다.** 그것은 반대로 "그 앱만 VPN 안으로 끌어들이는" 것이어서,
  엔진이 패킷을 버리면 허용한 앱이 오히려 인터넷이 안 됩니다.

### v1.0에서 허용한 앱(예: 피클)까지 막히던 문제 — v2.0.0에서 고친 것

1. **방향 수정**: 허용 앱을 `addDisallowedApplication`(VPN 제외)으로 넘긴다. (v1은 반대였을 가능성이 큼)
2. **허용 목록이 바뀌면 즉시 터널 재구성**: 지금 터널이 만들어진 목록과 원하는 목록을 **정렬된 전체 집합**으로
   비교하고, 하나라도 다르면 그 자리에서 터널을 다시 만든다. (`TunnelSync.needsRebuild`)
   → 앱을 추가했는데 예전 목록으로 계속 막히는 일이 없다.
3. **삼성 One UI / DNS 문제 방어**:
   - VPN에 IPv4·IPv6 주소와 라우트를 모두 넣고 `allowFamily(AF_INET/AF_INET6)` 를 지정
   - DNS 서버를 직접 지정(`1.1.1.1`, `8.8.8.8`, IPv6 DNS)해 "DNS 없는 VPN" 상태를 만들지 않음
   - `setUnderlyingNetworks(실제 회선)` 로 인터넷 회선을 명시(없으면 시스템 기본)
   - 네트워크가 바뀔 때마다(와이파이↔모바일) 자동으로 다시 적용
4. **패키지 이름 그대로 사용**: 허용 목록은 앱 이름표가 아니라 **패키지 이름**으로 저장한다.
   `NameNotFoundException` 이 나면 조용히 넘어가지 않고 **화면에 실패한 패키지와 이유를 표시**한다.
5. **진단 화면**: TUN으로 실제 들어온 패킷을 프로토콜/주소/포트로 보여 주고,
   `ConnectivityManager.getConnectionOwnerUid` 로 **어느 앱(패키지)의 패킷인지** 역추적한다.
   → 허용한 앱의 패킷이 보이면 "VPN 제외가 실제로 안 먹었다"는 것을 바로 알 수 있다.
6. **허용 앱이 0개면 터널을 만들지 않는다**(모든 앱이 막히는 사고 방지).

### v2.0.1 — 필수 시스템 네트워크 서비스 자동 허용 (기본 켜짐)

앱 하나만 골라 쓰려 해도, 그 앱이 인터넷을 쓰려면 **구글 플레이 서비스·NetworkStack·WebView** 같은
시스템 연결 서비스가 같이 통신해야 합니다. 이들이 TUN으로 들어와 버려지면 허용한 앱까지
"인터넷 없음"처럼 보이거나 로그인·푸시·다운로드가 실패합니다(삼성 One UI에서 특히).

그래서 v2.0.1부터는 아래 패키지 중 **기기에 설치된 것만** 골라 `addDisallowedApplication`(VPN 제외)에
자동으로 넣습니다. 설정 화면의 **"인터넷 유지용 최소 시스템 서비스 자동 허용"** 스위치로 끌 수 있고,
**기본값은 켜짐**입니다.

| 패키지 | 역할 |
| --- | --- |
| `com.google.android.gms` | Google Play 서비스 |
| `com.google.android.gsf` | Google 서비스 프레임워크 |
| `com.android.networkstack` | NetworkStack |
| `com.google.android.networkstack` | Google NetworkStack |
| `com.android.captiveportallogin` | Captive Portal 로그인 |
| `com.google.android.captiveportallogin` | Google Captive Portal 로그인 |
| `com.android.providers.downloads` | 다운로드 관리자 |
| `com.google.android.webview` | Android System WebView |
| `com.android.webview` | WebView |

- **설치되지 않은 패키지는 조용히 건너뜁니다.** 오류로 보고하지 않습니다(제외 실패 목록에도 넣지 않음).
- **`com.android.vending`(Play 스토어)과 나머지 사용자 앱은 그대로 막힙니다.** 사용자가 직접 고른 앱만 예외입니다.
- 터널이 "무엇을 빼고 만들어졌는지"는 **사용자 앱 + 자동 허용 시스템 서비스 전체 목록**으로 비교합니다.
  그래서 스위치를 껐다 켜도 그 자리에서 터널이 다시 만들어집니다(`TunnelSync.effective` + `needsRebuild`).
- **진단** 탭에 "자동 허용된 시스템 서비스"로 실제 제외된 패키지가 표시됩니다.

### v2.0.5 — 상단 UI 슬림화 (앱 목록이 화면 절반 이상 보이게)

S25 실기기에서 위쪽 상태 카드가 4줄짜리 설명까지 펼쳐진 탓에 앱 목록이 2~3줄만 보이던 문제를 고쳤습니다.
기능은 그대로 두고 **세로로 쓰는 공간만** 줄였습니다.

1. **상태 카드 컴팩트화** (`StatusCard`)
   - 카드 패딩 16dp → (14, 8, 2, 2)dp, 제목 18sp → 17sp, 점 10dp → 9dp
   - `허용 앱 N개 · 나머지 앱은 모바일 데이터 차단` 과 `막은 패킷 N개(HH MB)` 를 **한 줄(12sp)** 로 합침
   - 두 설정을 **제목 한 줄 + 스위치** 행(34dp)으로 바꾸고, 긴 설명은 옆의 **`?`** 를 누를 때만 펼침
     (`인터넷 유지용 최소 시스템 서비스 자동 허용` → `시스템 서비스 자동 허용`)
2. **탭 바** 세로 패딩 10dp → 7dp, 글자 13sp, 모서리 10dp, 사이 6dp
3. **검색창** 56dp `OutlinedTextField` → 38dp `BasicTextField`(`CompactSearchField`), **새로고침** 버튼도 38dp 높이로 맞춤
4. **`시스템 앱까지 보기` 행** 체크박스 22dp·글자 12sp 로 줄이고 행 전체를 눌러도 토글되게 함
5. **앱 목록 행** 아이콘 34dp → 30dp, 세로 패딩 6dp → 3dp, 이름 14sp, 체크박스 22dp (행 높이 약 52dp → 41dp)

결과: 앱 목록이 보이는 영역이 화면의 약 65%(700dp 기준 450dp)로 늘어 **약 10개 앱 행**이 한 화면에 들어갑니다.

### v2.0.4 — 앱 제한기에 새로 설치한 앱이 안 보이던 문제 + 새로고침

1. **런처 아이콘 필터 제거** (`InstalledAppsRepository`)
   v2.0.3까지는 `queryIntentActivities(CATEGORY_LAUNCHER)` 로 런처 아이콘이 있는 앱만 기본 목록에 넣었습니다.
   그래서 **런처 아이콘 없이 백그라운드 서비스로만 도는 일반 설치 앱**(자동매매 봇, 위젯만 있는 앱 등)은
   설치돼 있어도 목록에 보이지 않았습니다. 이제 **설치된 일반 앱은 모두** 기본 목록에 넣고,
   **시스템 앱만** `시스템 앱까지 보기` 체크로 가립니다. 어떤 앱을 넣을지는 `AppListRules`(순수 함수)가 정합니다.
   - 런처 인텐트 조회는 안드로이드 11+ 패키지 가시성(`QUERY_ALL_PACKAGES` 유무·제조사 처리)에 따라
     결과가 달라질 수 있어, 목록 구성에서 아예 뺐습니다(`getInstalledApplications` 만 사용).
2. **화면 복귀 시 자동 갱신** (`MainViewModel.onResumed`)
   앱을 재실행하기 전까지 새로 설치한 앱이 반영되지 않던 문제를 고쳤습니다. 이제 설정 화면에서
   앱을 설치/삭제하고 돌아오면 목록이 자동으로 다시 읽힙니다.
3. **새로고침 버튼** (`HomeScreen` 허용 앱 탭)
   검색창 오른쪽의 **새로고침** 버튼을 누르면 즉시 다시 읽고, 버튼이 `불러오는 중`으로 바뀌었다가
   **"앱 N개를 새로 불러왔어요"** 스낵바로 결과를 알려 줍니다. 목록 위에는 `앱 N개 · 허용 M개` 가 표시됩니다.

### v2.0.3 — 와이파이 전환 시 차단이 안 풀리던 버그

1. **네트워크 콜백을 `registerDefaultNetworkCallback` → `NetworkRequest` 로 교체**
   VPN 터널이 켜져 있으면 **VPN 자신이 기본 네트워크**가 됩니다. 그래서 v2.0.2까지 쓴
   `registerDefaultNetworkCallback` 은 그 뒤로 Wi-Fi 를 연결하거나 끊어도 `onAvailable`/`onLost` 를
   제때 주지 않았고, 와이파이 일시정지도 모바일 복구도 일어나지 않았습니다.
   이제 `NetworkRequest.Builder().addCapability(NET_CAPABILITY_INTERNET).addCapability(NET_CAPABILITY_NOT_VPN)`
   으로 **VPN이 아닌 실제 회선만** 감시합니다(`registerNetworkCallback(request, callback)`).
   (`NetworkRequest.Builder()` 는 만든 직후 `NOT_VPN` 을 기본으로 갖지만, 뜻을 분명히 하려고 직접 적었습니다.)
2. **VPN 이벤트 무시 + 150ms 디바운스**
   콜백마다 `applySettings()` 를 부르면 Wi-Fi 연결 직후(검증 전/후) 여러 번 터널을 다시 만들어 깜빡입니다.
   VPN(`TRANSPORT_VPN`) 이벤트는 버리고, 나머지는 `handler.removeCallbacks` 로 150ms 모아 한 번만 반영합니다.
3. **회선 판별을 순수 함수로 고정** (`NetworkWatch`)
   - `TRANSPORT_VPN` 은 회선에서 **항상 제외**합니다.
   - `TRANSPORT_WIFI` + `NET_CAPABILITY_INTERNET` 이면 **`VALIDATED` 를 기다리지 않고** 바로 와이파이로 봅니다
     (막 연결된 와이파이는 검증이 몇 초 늦게 붙습니다).
   - Wi-Fi 와 모바일이 같이 잡히면 **Wi-Fi 우선**.
   - `tunnelNeeded(enabled, pauseOnWifi, allowedCount, kind)` 는 러스트 `state::decide` 와 같은 규칙이며,
     서비스와 화면이 **같은 함수**로 판단해 서로 어긋나지 않습니다.
4. **5초 안전망** — 제조사(삼성 One UI 등)에서 콜백이 누락·지연되는 경우를 대비해, 서비스가 5초마다
   "회선이 바뀌었거나 필요/실제가 어긋났는지"만 확인하고 그때만 다시 적용합니다. 터널 생성 실패 후에는
   30초 쉬었다 다시 시도합니다.
5. **앱 복귀 시 즉시 동기화** — `MainViewModel.syncTunnelWithNetwork()` 가 `onResumed()` 와 진단 갱신 때
   설정·현재 회선·`VpnState.running` 을 비교해, 어긋나 있으면 `AllowlistVpnService.refresh()` 로 맞춥니다.
   (와이파이인데 터널이 열려 있음 → 닫기, 와이파이가 끊겼는데 쉬고 있음 → 다시 열기)
6. **`setUnderlyingNetworks` 개선** — `allNetworks` 의 첫 회선을 고르던 것을 **Wi-Fi 우선, 인터넷 되는 실제 회선 전체**로
   바꿨습니다(Wi-Fi·모바일이 같이 잡혀도 모바일을 고르지 않음).
7. **터널 종료/재시작 정리** — `closeTunnel()` 은 터널 객체가 없어도 Rust 루프를 반드시 멈추고,
   `Engine::stop_tunnel()` 은 스레드가 **fd 사용을 끝낼 때까지(최대 2초 확인 후) join** 한 뒤에 돌아갑니다.
   Android 가 fd 를 닫는 순서가 지켜지므로 이중 close 가 없습니다. Rust 쪽 `start_tunnel` 을 메서드로 빼고
   `tunnel_start_stop_cycle_is_safe` 테스트로 "닫고 다시 열기"를 고정했습니다.

### v2.0.2 — 상태 표시·VPN 자동 복구·모바일 데이터 꺼짐 안내

1. **`key=value` 파서 버그 수정**
   엔진의 상태 요약은 `state=active;tunnel_needed=true;state_label=차단 중;reason=허용 앱만 데이터 사용`
   처럼 **`;` 로 이은 한 줄**입니다. v2.0.1 파서는 `\n` 으로만 나눠서 이 줄 전체가 `state` 값이 되어
   화면 위쪽에 원문이 그대로 보이고 `차단 중` 상태도 인식되지 않았습니다.
   이제 `parseKeyValue` 가 **`\n` 과 `;` 둘 다** 나누고, `FirewallDecision.fromKeyValues`·`BlockedStats` 가
   정확히 읽습니다(`EngineOutputTest`, 러스트 `to_line_is_semicolon_separated_pairs`).
2. **앱 시작/복귀 시 VPN 상태 일치**
   업데이트 후 저장된 `enabled=true` 만 남아 스위치는 켜져 보이는데 `AllowlistVpnService` 가
   안 떠 있던 문제를 고쳤습니다(`MainViewModel.reconcileVpnState`).
   - VPN 권한이 이미 있고(`VpnService.prepare == null`) 서비스가 안 떠 있으면 **자동으로 다시 띄웁니다**.
   - 권한이 없으면(`prepare != null`) 스위치를 끄고 `NativeCore.setEnabled(false)` 로 맞춥니다.
   - 허용 앱이 0개인데 켜져 있으면 끕니다.
   - `StatusCard` 는 **스위치는 켜졌는데 VPN이 안 돌 때** 빨간 점과
     "스위치는 켜져 있지만 VPN이 동작하지 않아 지금은 차단되지 않아요" 를 보여 줍니다.
     초록 점은 실제로 터널/차단이 돌 때만 켜집니다.
3. **모바일 데이터 꺼짐 안내**
   `TelephonyManager.isDataEnabled`(API 33+)와 `Settings.Global "mobile_data"`(API 26+)로
   모바일 데이터가 꺼져 있는지 확인하고(권한 필요 없음, `runCatching`), 꺼져 있으면 홈 화면 위쪽에
   **"모바일 데이터가 꺼져 있어요"** 배너와 **"모바일 데이터 설정 열기"** 버튼을 보여 줍니다.
   (인터넷 연결 패널 → 데이터 로밍 설정 → 무선 설정 → 설정 순으로 열리는 화면을 고릅니다.)

#### TUN fd 소유권 (v2.0.1에서 다시 확인)

- fd는 Android `ParcelFileDescriptor`가 소유합니다. 러스트 루프는 `ManuallyDrop<File>` 로 감싸
  **절대 fd를 닫지 않고**, `read`/`poll` 만 합니다(`packet.rs`).
- 터널을 닫을 때는 `NativeCore.stopTunnel()`(루프 정지 + 스레드 join, poll 타임아웃 250ms)을 **먼저** 부르고
  그다음 `ParcelFileDescriptor.close()` 를 부릅니다. 그래서 이중 close도, 닫힌 fd를 읽는 일도 없습니다.
- 이 규칙은 유닛 테스트 `packet::tests::tun_loop_does_not_close_the_fd` 로 고정했습니다
  (루프가 끝난 뒤 `fcntl(F_GETFL)` 이 성공해야 통과).

---

## 3. 데이터 한도 (한 달 / 하루, MB / GB)

- 기준: **한 달(기본)** 또는 **하루** — 화면에서 토글
- 용량: **MB / GB** 선택 + 프리셋(100·300·500 MB, 1·2·5·10·20·50 GB) + 직접 입력
- 계산은 전부 러스트 엔진(`usage.rs`)이 한다.
  - 월간: **이번 달** 모바일 사용량과 비교, `한도 ÷ 이번 달 일수` 로 하루 권장량, `남은 양 ÷ 남은 날` 로 하루 허용량
  - 일간: **오늘** 모바일 사용량과 비교
- 단위는 통신사 요금 기준과 같은 10진 단위(1 MB = 1,000,000 B, 1 GB = 1,000,000,000 B)
- 상태: 여유(<70%) / 주의(≥70%) / 거의 다 씀(≥90%) / 한도 초과(≥100%)

---

## 4. 빌드

### 러스트 엔진 (테스트 + Android 라이브러리)

```bash
cd rust-engine
cargo test                      # 유닛 테스트 58개
ANDROID_NDK_HOME=/path/to/ndk ./build-android.sh   # arm64-v8a, armeabi-v7a, x86_64
```

`build-android.sh` 는 NDK의 clang 대신 Rust에 들어 있는 `rust-lld` 와 NDK sysroot 스텁만 사용합니다.
(외부 크레이트가 없으므로 `cargo` 만 있으면 됩니다.)

### 안드로이드 앱

```bash
cd android
./gradlew testDebugUnitTest     # Kotlin 유닛 테스트 67개
./gradlew assembleDebug         # app/build/outputs/apk/debug/app-debug.apk (3 ABI)
./gradlew assembleRelease       # app/build/outputs/apk/release/app-release.apk (슬림, arm64-v8a)
```

`release` 는 R8 코드 압축 + 리소스 축소에 `arm64-v8a` `.so` 만 넣는 슬림 빌드입니다(약 1.6 MiB).
서명은 디버그 키를 그대로 쓰므로 기존 디버그 APK 위에 지우지 않고 덮어 설치됩니다.
`RustEngine` 은 JNI 이름이 고정이라 `proguard-rules.pro` 에서 이름 유지 규칙을 걸어 두었습니다
(빼면 엔진을 못 찾아 앱은 켜지지만 기능이 사라집니다).

---

## 5. 사용

1. 앱을 열고 **허용 앱** 탭에서 데이터를 쓰게 할 앱을 여러 개 체크
   (앱을 새로 설치했는데 목록에 안 보이면 검색창 옆 **새로고침**을 누르세요. 화면으로 돌아올 때도 자동 갱신됩니다.)
2. **데이터 한도** 탭에서 `한 달`/`하루`, `MB`/`GB` 를 고르고 용량 선택(또는 직접 입력) 후 저장
3. 위쪽 스위치를 켜면 VPN 권한을 묻고, 허용한 앱만 데이터를 씁니다
4. 위쪽 **시스템 서비스 자동 허용** 스위치를 확인
   (기본 켜짐 — 앱 하나만 골라도 인터넷이 되게 하려면 켜 두세요. 자세한 설명은 옆 `?` 를 누르면 펼쳐집니다)
5. **진단** 탭에서 VPN에서 제외된 앱·자동 허용된 시스템 서비스, 제외 실패한 앱, 막힌 패킷과 그 주인 앱을 확인

와이파이에서는 멈추기: 켜 두면 와이파이에 연결된 동안 차단이 잠시 풀리고, 모바일로 돌아오면 자동으로 다시 켜집니다.

---

## 6. 제한 사항

- 실제 휴대폰에서 자동 테스트를 돌릴 수는 없어서, APK는 **빌드·유닛 테스트까지만 검증**했습니다.
  (JNI 경계는 호스트 JVM에 `.so`를 직접 올려 24개 함수를 모두 호출해 검증했습니다.)
- 사용량은 `NetworkStatsManager` 기준이며, 제조사/통신사에 따라 집계 시점이 몇 분 늦을 수 있습니다.
  사용 정보 접근 권한이 없으면 `TrafficStats`(부팅 후 누적)로 대체합니다.
- 시스템 앱·다른 사용자 프로필(업무 프로필) 앱은 VPN 제외가 되지 않을 수 있습니다. 진단 탭에 표시됩니다.
- 이 앱과 **다른 VPN 앱을 동시에** 켤 수는 없습니다(안드로이드 제약).
