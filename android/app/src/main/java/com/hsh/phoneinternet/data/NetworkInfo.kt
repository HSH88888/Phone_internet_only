package com.hsh.phoneinternet.data

/** 현재 인터넷 회선 종류. Rust 엔진의 `NetworkKind`와 인덱스가 같다. */
enum class NetworkInfo(val rustIndex: Int, val label: String) {
    NONE(0, "연결 없음"),
    WIFI(1, "와이파이"),
    CELLULAR(2, "모바일 데이터"),
    OTHER(3, "기타 회선"),
}
