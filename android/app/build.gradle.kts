plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "io.github.sampathkosireddy.homemediaserver"
  compileSdk = 37

  defaultConfig {
    applicationId = "io.github.sampathkosireddy.homemediaserver"
    minSdk = 29
    // Stay on 36 for now: apps targeting 37 (Android 17) must also ask for the
    // "Nearby devices" local network permission before serving the TV.
    targetSdk = 36
    versionCode = 4
    versionName = "0.3.1"
  }

  buildTypes {
    release {
      // Shrink and optimise (R8): the APK drops from ~29 MB to a few MB.
      // Signed outside Gradle with apksigner, so the key's password never sits in a file.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = false
    shaders = false
  }
  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.kotlinx.coroutines.android)

  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  debugImplementation(libs.androidx.compose.ui.tooling)

  testImplementation(libs.junit)
}
