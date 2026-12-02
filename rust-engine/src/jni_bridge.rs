//! Android가 부르는 raw JNI C-ABI 함수.
//!
//! `jni` 크레이트를 쓰지 않고, JNI 명세에 정해진 함수 테이블(`JNINativeInterface`)을
//! `#[repr(C)]` 구조체로 직접 선언해서 쓴다. 실제로 쓰는 것은 문자열 3개
//! (`GetStringUTFChars`, `ReleaseStringUTFChars`, `NewStringUTF`) 뿐이고,
//! 나머지 칸은 자리만 지키는 포인터다.
//!
//! 자바 클래스: `com.hsh.phoneinternet.core.RustEngine`
//! (Kotlin `object`의 external 함수라 두 번째 인자는 jobject 인스턴스지만 ABI는 같다.)

#![allow(non_camel_case_types)]

use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::{Arc, Mutex, OnceLock};

use crate::allowlist::Allowlist;
use crate::packet::{spawn_tun_loop, PacketStats, TunControl};
use crate::state::{self, FirewallSettings, NetworkKind};
use crate::usage::{CapStatus, DataCap, UsageSnapshot};
use crate::{ENGINE_NAME, ENGINE_VERSION};

type jboolean = u8;
type jint = i32;
type jlong = i64;
type jdouble = f64;
type jstring = *mut c_void;
type jobject = *mut c_void;

type P = *const c_void;

/// JNI 함수 테이블(JNINativeInterface). 앞에서부터 순서가 명세로 고정되어 있다.
#[repr(C)]
pub struct JniNativeInterface {
    reserved: [P; 4],
    /// GetVersion(4) ~ GetMethodID(33)
    core: [P; 30],
    /// CallObjectMethod(34) ~ CallVoidMethodA(63)
    call: [P; 30],
    /// CallNonvirtual*(64) ~ CallNonvirtualVoidMethodA(93)
    call_nonvirtual: [P; 30],
    /// GetFieldID(94) ~ SetDoubleField(112)
    fields: [P; 19],
    /// GetStaticMethodID(113) ~ CallStaticVoidMethodA(143)
    static_call: [P; 31],
    /// GetStaticFieldID(144) ~ SetStaticDoubleField(162)
    static_fields: [P; 19],
    /// NewString(163)
    new_string: P,
    /// GetStringLength(164)
    get_string_length: P,
    /// GetStringChars(165)
    get_string_chars: P,
    /// ReleaseStringChars(166)
    release_string_chars: P,
    /// NewStringUTF(167)
    new_string_utf: Option<unsafe extern "system" fn(*mut JniEnv, *const c_char) -> jstring>,
    /// GetStringUTFLength(168)
    get_string_utflength: P,
    /// GetStringUTFChars(169)
    get_string_utfchars:
        Option<unsafe extern "system" fn(*mut JniEnv, jstring, *mut jboolean) -> *const c_char>,
    /// ReleaseStringUTFChars(170)
    release_string_utfchars: Option<unsafe extern "system" fn(*mut JniEnv, jstring, *const c_char)>,
    /// GetArrayLength(171)
    get_array_length: P,
}

/// JNIEnv: 함수 테이블을 가리키는 포인터 하나.
#[repr(C)]
pub struct JniEnv {
    table: *const JniNativeInterface,
}

unsafe fn table<'a>(env: *mut JniEnv) -> Option<&'a JniNativeInterface> {
    if env.is_null() {
        return None;
    }
    let table = (*env).table;
    if table.is_null() {
        None
    } else {
        Some(&*table)
    }
}

unsafe fn jstring_to_rust(env: *mut JniEnv, value: jstring) -> Option<String> {
    if value.is_null() {
        return None;
    }
    let table = table(env)?;
    let get = table.get_string_utfchars?;
    let release = table.release_string_utfchars?;
    let pointer = get(env, value, std::ptr::null_mut());
    if pointer.is_null() {
        return None;
    }
    let text = CStr::from_ptr(pointer).to_string_lossy().into_owned();
    release(env, value, pointer);
    Some(text)
}

unsafe fn rust_to_jstring(env: *mut JniEnv, text: &str) -> jstring {
    if env.is_null() {
        return std::ptr::null_mut();
    }
    let table = match table(env) {
        Some(table) => table,
        None => return std::ptr::null_mut(),
    };
    let new_string = match table.new_string_utf {
        Some(function) => function,
        None => return std::ptr::null_mut(),
    };
    match CString::new(text) {
        Ok(c_text) => new_string(env, c_text.as_ptr()),
        // 중간에 NUL이 있으면 잘라서 넘긴다.
        Err(error) => {
            let bytes = error.into_vec();
            let truncated = String::from_utf8_lossy(&bytes).into_owned();
            match CString::new(truncated) {
                Ok(c_text) => new_string(env, c_text.as_ptr()),
                Err(_) => std::ptr::null_mut(),
            }
        }
    }
}

/// 엔진 전체 상태.
struct Engine {
    allowlist: Allowlist,
    cap: Option<DataCap>,
    enabled: bool,
    pause_on_wifi: bool,
    stats: Arc<PacketStats>,
    control: Option<Arc<TunControl>>,
    thread: Option<std::thread::JoinHandle<()>>,
}

impl Default for Engine {
    fn default() -> Self {
        Self {
            allowlist: Allowlist::new(),
            cap: None,
            enabled: false,
            pause_on_wifi: false,
            stats: Arc::new(PacketStats::new()),
            control: None,
            thread: None,
        }
    }
}

impl Engine {
    fn stop_tunnel(&mut self) -> bool {
        let was_running = self.control.as_ref().map(|c| c.is_running()).unwrap_or(false)
            || self.thread.is_some();
        if let Some(control) = self.control.take() {
            control.request_stop();
        }
        if let Some(thread) = self.thread.take() {
            // poll 타임아웃이 250ms라 곧 끝난다.
            let _ = thread.join();
        }
        was_running
    }

    fn decision_line(&self, network: NetworkKind) -> String {
        let settings = FirewallSettings::new(self.enabled, self.pause_on_wifi, self.allowlist.len());
        state::decide(settings, network).to_line()
    }
}

fn engine() -> &'static Mutex<Engine> {
    static ENGINE: OnceLock<Mutex<Engine>> = OnceLock::new();
    ENGINE.get_or_init(|| Mutex::new(Engine::default()))
}

fn with_engine<R>(function: impl FnOnce(&mut Engine) -> R) -> R {
    let mut guard = match engine().lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    function(&mut guard)
}

// ---------------------------------------------------------------------------
// 내보내는 JNI 함수들
// ---------------------------------------------------------------------------

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_version(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    rust_to_jstring(env, ENGINE_VERSION)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_engineInfo(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    let text = format!(
        "name={}\nversion={}\ndependencies=0\ncrate_types=lib,cdylib\nrust=std\n",
        ENGINE_NAME, ENGINE_VERSION
    );
    rust_to_jstring(env, &text)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_setEnabled(
    _env: *mut JniEnv,
    _this: jobject,
    enabled: jboolean,
) -> jboolean {
    with_engine(|engine| {
        engine.enabled = enabled != 0;
        if !engine.enabled {
            engine.stop_tunnel();
        }
        if engine.enabled {
            1
        } else {
            0
        }
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_isEnabled(
    _env: *mut JniEnv,
    _this: jobject,
) -> jboolean {
    with_engine(|engine| if engine.enabled { 1 } else { 0 })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_addApp(
    env: *mut JniEnv,
    _this: jobject,
    package: jstring,
) -> jboolean {
    let name = match jstring_to_rust(env, package) {
        Some(name) => name,
        None => return 0,
    };
    with_engine(|engine| if engine.allowlist.add(&name) { 1 } else { 0 })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_removeApp(
    env: *mut JniEnv,
    _this: jobject,
    package: jstring,
) -> jboolean {
    let name = match jstring_to_rust(env, package) {
        Some(name) => name,
        None => return 0,
    };
    with_engine(|engine| if engine.allowlist.remove(&name) { 1 } else { 0 })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_toggleApp(
    env: *mut JniEnv,
    _this: jobject,
    package: jstring,
) -> jboolean {
    let name = match jstring_to_rust(env, package) {
        Some(name) => name,
        None => return 0,
    };
    with_engine(|engine| if engine.allowlist.toggle(&name) { 1 } else { 0 })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_hasApp(
    env: *mut JniEnv,
    _this: jobject,
    package: jstring,
) -> jboolean {
    let name = match jstring_to_rust(env, package) {
        Some(name) => name,
        None => return 0,
    };
    with_engine(|engine| if engine.allowlist.contains(&name) { 1 } else { 0 })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_clearApps(
    _env: *mut JniEnv,
    _this: jobject,
) {
    with_engine(|engine| engine.allowlist.clear());
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_appCount(
    _env: *mut JniEnv,
    _this: jobject,
) -> jint {
    with_engine(|engine| engine.allowlist.len() as jint)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_appsCsv(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    let csv = with_engine(|engine| engine.allowlist.to_csv());
    rust_to_jstring(env, &csv)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_setCap(
    env: *mut JniEnv,
    _this: jobject,
    period: jstring,
    amount: jdouble,
    unit: jstring,
) -> jstring {
    let period_text = jstring_to_rust(env, period).unwrap_or_default();
    let unit_text = jstring_to_rust(env, unit).unwrap_or_default();
    let cap = DataCap::parse(&period_text, amount, &unit_text);
    let line = with_engine(|engine| {
        engine.cap = cap;
        match cap {
            Some(cap) => cap.to_line(),
            None => "cap=none;error=invalid".to_string(),
        }
    });
    rust_to_jstring(env, &line)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_clearCap(
    _env: *mut JniEnv,
    _this: jobject,
) {
    with_engine(|engine| engine.cap = None);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_capLine(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    let line = with_engine(|engine| match engine.cap {
        Some(cap) => cap.to_line(),
        None => "cap=none".to_string(),
    });
    rust_to_jstring(env, &line)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_evaluate(
    env: *mut JniEnv,
    _this: jobject,
    today_bytes: jlong,
    month_bytes: jlong,
    session_bytes: jlong,
    allowed_today_bytes: jlong,
    year: jint,
    month: jint,
    day: jint,
) -> jstring {
    let cap = with_engine(|engine| engine.cap);
    let snapshot = UsageSnapshot::new(
        today_bytes.max(0) as u64,
        month_bytes.max(0) as u64,
        session_bytes.max(0) as u64,
    )
    .with_allowed(allowed_today_bytes.max(0) as u64);
    let status = CapStatus::evaluate(cap, &snapshot, year, month.max(1) as u32, day.max(1) as u32);
    let lines = status.to_lines();
    rust_to_jstring(env, &lines)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_setPauseOnWifi(
    _env: *mut JniEnv,
    _this: jobject,
    pause: jboolean,
) {
    with_engine(|engine| engine.pause_on_wifi = pause != 0);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_firewallState(
    env: *mut JniEnv,
    _this: jobject,
    network_kind: jint,
) -> jstring {
    let line = with_engine(|engine| engine.decision_line(NetworkKind::from_index(network_kind)));
    rust_to_jstring(env, &line)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_startTunnel(
    _env: *mut JniEnv,
    _this: jobject,
    fd: jint,
) -> jint {
    with_engine(|engine| {
        if engine.control.as_ref().map(|c| c.is_running()).unwrap_or(false) {
            return -1; // 이미 돌고 있음
        }
        // 이전 스레드가 남아 있으면 정리한다.
        engine.stop_tunnel();
        if fd < 0 {
            return -2;
        }
        let control = Arc::new(TunControl::new());
        let stats = Arc::clone(&engine.stats);
        let thread = spawn_tun_loop(fd, stats, Arc::clone(&control));
        engine.control = Some(control);
        engine.thread = Some(thread);
        0
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_stopTunnel(
    _env: *mut JniEnv,
    _this: jobject,
) -> jint {
    with_engine(|engine| {
        engine.stop_tunnel();
        0
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_tunnelRunning(
    _env: *mut JniEnv,
    _this: jobject,
) -> jboolean {
    with_engine(|engine| {
        let running = engine
            .control
            .as_ref()
            .map(|control| control.is_running())
            .unwrap_or(false);
        if running {
            1
        } else {
            0
        }
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_statsLine(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    let lines = with_engine(|engine| engine.stats.snapshot().to_lines());
    rust_to_jstring(env, &lines)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_recentFlows(
    env: *mut JniEnv,
    _this: jobject,
) -> jstring {
    let lines = with_engine(|engine| {
        engine
            .stats
            .recent_flows()
            .iter()
            .map(|flow| flow.to_line())
            .collect::<Vec<_>>()
            .join("\n")
    });
    rust_to_jstring(env, &lines)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_resetStats(
    _env: *mut JniEnv,
    _this: jobject,
) {
    with_engine(|engine| engine.stats.reset());
}

/// JNI에서 넘어온 문자열이 그대로 돌아오는지 확인하는 개발용 함수.
#[no_mangle]
pub unsafe extern "system" fn Java_com_hsh_phoneinternet_core_RustEngine_echo(
    env: *mut JniEnv,
    _this: jobject,
    text: jstring,
) -> jstring {
    let value = jstring_to_rust(env, text).unwrap_or_else(|| "<null>".to_string());
    rust_to_jstring(env, &value)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn engine_test_helpers_do_not_need_jni() {
        // JNI 없이도 엔진 상태 전이를 확인할 수 있어야 한다.
        let mut engine = Engine::default();
        assert_eq!(engine.allowlist.len(), 0);
        engine.allowlist.add("com.kakao.talk");
        engine.enabled = true;
        let line = engine.decision_line(NetworkKind::Cellular);
        assert!(line.contains("state=active"));
        engine.pause_on_wifi = true;
        let line = engine.decision_line(NetworkKind::Wifi);
        assert!(line.contains("state=paused_on_wifi"));
    }

    #[test]
    fn jni_table_offsets_are_stable() {
        // 구조체 크기 = 172개의 포인터 (GetArrayLength까지).
        let expected = std::mem::size_of::<P>() * 172;
        assert_eq!(std::mem::size_of::<JniNativeInterface>(), expected);
    }
}
