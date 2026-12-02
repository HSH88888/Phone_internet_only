//! # phone_internet_core
//!
//! 순수 러스트(std만 사용, 외부 크레이트 0개)로 작성한 데이터 제한 엔진.
//!
//! 구성:
//! - [`allowlist`] : 여러 앱을 동시에 허용하는 허용 목록 관리
//! - [`usage`]     : 한 달/하루 기준 데이터 한도와 사용량 계산 (MB/GB 지원)
//! - [`state`]     : 방화벽 상태 기계 (꺼짐/시작 중/차단 중/와이파이 일시정지)
//! - [`packet`]    : IPv4/IPv6 패킷 파서와 TUN fd 처리 루프
//! - [`jni_bridge`]: Android가 부르는 raw JNI C-ABI 함수 (`jni` 크레이트 없음)
//!
//! 안드로이드 쪽(`android/`)은 OS가 요구하는 최소한의 껍데기만 담당하고,
//! 판단과 계산은 모두 이 엔진이 한다.

pub mod allowlist;
pub mod log;
pub mod packet;
pub mod state;
pub mod usage;

pub mod jni_bridge;

/// 엔진 버전. Android UI와 진단 화면에서 확인용으로 쓴다.
pub const ENGINE_VERSION: &str = env!("CARGO_PKG_VERSION");

/// 엔진 이름(라이브러리 로딩 확인용).
pub const ENGINE_NAME: &str = "phone_internet_core";
