plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  // 445 (v1.0.10): the secrets Gradle plugin REMOVED — zero
  // references anywhere: UPDATE_API_URL / TARGET_REPO are plain
  // `private const val`s in UpdateChecker.kt, no code reads any
  // secrets-plugin-generated BuildConfig field, and the repo has
  // no .env (only .env.example). The `secrets {}` block below is
  // removed with it. Catalog entry stays in libs.versions.toml.
}

android {
  namespace = "com.example"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.aistudio.crashdiagnoser"
    minSdk = 26
    targetSdk = 34
    versionCode = 14
    versionName = "1.0.13"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

  // 445 (v1.0.10): secrets block REMOVED with the plugin (above).

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // 1.0.10: androidx.navigation.compose REMOVED — zero references
  // anywhere in app/src (MainActivity/AppLogsScreen use the material3
  // NavigationBar/NavigationBarItem components, not androidx.navigation;
  // no NavController, NavHost or navigation import exists). The
  // catalog entry stays in libs.versions.toml (unused entries are
  // valid); only the dependency line is gone.
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // 1.0.10: converter.moshi / moshi.kotlin / retrofit REMOVED —
  // zero references anywhere in app/src (the update check uses
  // okhttp3 + org.json directly, see UpdateChecker.kt; no Retrofit
  // service, no @JsonClass, no Moshi adapter exists). okhttp stays:
  // UpdateChecker builds its own OkHttpClient. Catalog entries stay
  // in libs.versions.toml.
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // 445 (v1.0.10): logging-interceptor REMOVED — zero references
  // anywhere in app/src (no HttpLoggingInterceptor is ever built;
  // the update check uses a plain OkHttpClient).
  // 1.0.10: removed with converter.moshi / retrofit (see above).
  implementation(libs.okhttp)
  // 1.0.10: removed — zero references (see above).
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // 1.0.10: ksp moshi codegen REMOVED — no @JsonClass anywhere, so
  // there is nothing for it to generate. Room's ksp line above stays.
}
