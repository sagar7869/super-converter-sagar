plugins {
    // AGP 8.10.x supports compileSdk 36 and is compatible with Gradle 8.11.1.
    id("com.android.application") version "8.10.1" apply false
    // Google Mobile Ads 24.9.0 ships Kotlin 2.2 metadata; use matching compiler/plugin.
    id("org.jetbrains.kotlin.android") version "2.2.0" apply false
}
