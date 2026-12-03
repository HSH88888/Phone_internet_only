# ---------------------------------------------------------------------------
# JNI / Rust 엔진 보호
# ---------------------------------------------------------------------------
# `RustEngine`은 `external`(native) 함수만 가진 Kotlin object다.
# 네이티브 쪽 심볼 이름이 `Java_com_hsh_phoneinternet_core_RustEngine_<메서드>`로
# 고정되어 있으므로, R8이 클래스나 메서드 이름을 바꾸면 System.loadLibrary 이후
# JNI 함수를 찾지 못해 엔진이 통째로 죽는다(앱은 살아 있지만 기능이 사라진다).
-keep class com.hsh.phoneinternet.core.RustEngine { *; }
-keep,includedescriptorclasses class com.hsh.phoneinternet.core.RustEngine { *; }

# native 메서드를 가진 다른 클래스가 생기더라도 이름은 유지한다.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---------------------------------------------------------------------------
# Parcelable / Serializable
# ---------------------------------------------------------------------------
# 인텐트 번들·상태 저장에서 리플렉션으로 읽히는 멤버들.
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# ---------------------------------------------------------------------------
# @Keep
# ---------------------------------------------------------------------------
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers,allowshrinking,allowoptimization class * {
    @androidx.annotation.Keep <methods>;
}
-keepclasseswithmembers,allowshrinking,allowoptimization class * {
    @androidx.annotation.Keep <fields>;
}

# ---------------------------------------------------------------------------
# 기타
# ---------------------------------------------------------------------------
# 디버깅에 필요한 원본 줄 번호는 유지(스택 트레이스가 읽히도록), 소스 파일명은 숨긴다.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# R8이 남기는 경고 중 무해한 것들(선택적 의존성) 억제
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
