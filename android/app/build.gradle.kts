plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.hsh.phoneinternet"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.hsh.phoneinternet"
    minSdk = 26
    targetSdk = 36
    versionCode = 7
    versionName = "2.0.4"

    // 순수 러스트 엔진(.so)을 jniLibs에서 그대로 APK에 넣는다.
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
  }

  buildTypes {
    release {
      // 슬림 릴리스: R8 코드 압축 + 리소스 축소
      isMinifyEnabled = true
      isShrinkResources = true

      // 기존 디버그 서명 키(v2.0.3 APK와 같은 키)로 서명해 앱을 지우지 않고 덮어 설치할 수 있게 한다.
      signingConfig = signingConfigs.getByName("debug")

      // 최신 안드로이드 폰(갤럭시 등, 64비트 ARM)용 .so만 넣는다.
      // defaultConfig의 3 ABI(디버그 빌드용)에 더해 이 필터가 적용되므로, 남는 ABI는
      // 아래 androidComponents 블록에서 APK 패키징 단계에 한 번 더 걷어낸다.
      ndk {
        abiFilters.clear()
        abiFilters += listOf("arm64-v8a")
      }

      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  testOptions {
    unitTests {
      isReturnDefaultValues = true
      all {
        it.testLogging { events("passed", "failed", "skipped") }
      }
    }
  }

  buildFeatures {
    compose = true
    buildConfig = false
  }

  lint {
    checkReleaseBuilds = false
    abortOnError = false
    checkDependencies = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

// 릴리스 APK에는 arm64-v8a 이외의 .so를 넣지 않는다.
// (defaultConfig의 abiFilters와 buildType의 abiFilters는 합쳐지므로, 패키징 단계에서 확정한다)
androidComponents {
  onVariants(selector().withBuildType("release")) { variant ->
    variant.packaging.jniLibs.excludes.addAll("lib/armeabi-v7a/**", "lib/x86_64/**")
  }
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.activity.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.material3)
  implementation(libs.kotlinx.coroutines.android)
  debugImplementation(libs.androidx.compose.ui.tooling)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
