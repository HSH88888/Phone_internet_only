# 한앱 데이터 v2.0.0 — 순수 러스트 엔진 + 최소 안드로이드 껍데기

휴대폰에서 **내가 고른 여러 앱만** 모바일 데이터를 쓰게 하고, 나머지 앱은 데이터를 막는 앱입니다.
데이터 한도를 **한 달 기준(기본)** 또는 **하루 기준**으로 정하고, **MB/GB** 로 용량을 고를 수 있으며,
지금까지 쓴 양과 남은 양을 보여 줍니다.

v2.0.0은 처음부터 다시 만든 버전입니다.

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
    core/KeyValue.kt         엔진의 key=value 결과·패킷 흐름 파싱
    data/SettingsStore.kt    설정 저장(허용 목록, 한도, 스위치)
    data/InstalledAppsRepository.kt  설치된 앱 목록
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
cargo test                      # 유닛 테스트 54개
ANDROID_NDK_HOME=/path/to/ndk ./build-android.sh   # arm64-v8a, armeabi-v7a, x86_64
```

`build-android.sh` 는 NDK의 clang 대신 Rust에 들어 있는 `rust-lld` 와 NDK sysroot 스텁만 사용합니다.
(외부 크레이트가 없으므로 `cargo` 만 있으면 됩니다.)

### 안드로이드 앱

```bash
cd android
./gradlew testDebugUnitTest     # Kotlin 유닛 테스트
./gradlew assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
```

---

## 5. 사용

1. 앱을 열고 **허용 앱** 탭에서 데이터를 쓰게 할 앱을 여러 개 체크
2. **데이터 한도** 탭에서 `한 달`/`하루`, `MB`/`GB` 를 고르고 용량 선택(또는 직접 입력) 후 저장
3. 위쪽 스위치를 켜면 VPN 권한을 묻고, 허용한 앱만 데이터를 씁니다
4. **진단** 탭에서 VPN에서 제외된 앱, 제외 실패한 앱, 막힌 패킷과 그 주인 앱을 확인

와이파이에서는 멈추기: 켜 두면 와이파이에 연결된 동안 차단이 잠시 풀리고, 모바일로 돌아오면 자동으로 다시 켜집니다.

---

## 6. 제한 사항

- 실제 휴대폰에서 자동 테스트를 돌릴 수는 없어서, APK는 **빌드·유닛 테스트까지만 검증**했습니다.
  (JNI 경계는 호스트 JVM에 `.so`를 직접 올려 24개 함수를 모두 호출해 검증했습니다.)
- 사용량은 `NetworkStatsManager` 기준이며, 제조사/통신사에 따라 집계 시점이 몇 분 늦을 수 있습니다.
  사용 정보 접근 권한이 없으면 `TrafficStats`(부팅 후 누적)로 대체합니다.
- 시스템 앱·다른 사용자 프로필(업무 프로필) 앱은 VPN 제외가 되지 않을 수 있습니다. 진단 탭에 표시됩니다.
- 이 앱과 **다른 VPN 앱을 동시에** 켤 수는 없습니다(안드로이드 제약).
