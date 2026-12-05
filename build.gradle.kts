// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  // 445 (v1.0.10): secrets plugin REMOVED here too (see
  // app/build.gradle.kts — zero references anywhere).
}
