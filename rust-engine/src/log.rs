//! 로그 helper.
//!
//! 안드로이드에서는 `liblog`의 `__android_log_write`를 직접 부르고(외부 크레이트 없이
//! `extern "C"` 선언만), 그 밖의 플랫폼(호스트 `cargo test`)에서는 표준 에러로 보낸다.

use std::ffi::CString;

#[cfg(target_os = "android")]
mod platform {
    use std::ffi::{c_char, c_int};

    pub const ANDROID_LOG_INFO: c_int = 4;

    extern "C" {
        pub fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
    }
}

pub const TAG: &str = "PhoneInternetCore";

/// 정보 로그 한 줄.
pub fn info(message: &str) {
    emit(message);
}

/// 오류 로그 한 줄.
pub fn error(message: &str) {
    emit(message);
}

fn emit(message: &str) {
    #[cfg(target_os = "android")]
    {
        if let (Ok(tag), Ok(text)) = (CString::new(TAG), CString::new(message)) {
            unsafe {
                platform::__android_log_write(
                    platform::ANDROID_LOG_INFO,
                    tag.as_ptr(),
                    text.as_ptr(),
                );
            }
            return;
        }
    }
    eprintln!("[{}] {}", TAG, message);
}
