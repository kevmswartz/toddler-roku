// A small app for the TV itself. It tells the phone app what is playing and moves playback when
// asked. Android only shares that with apps the owner has given notification access.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eli.toddlertv.helper"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.eli.toddlertv.helper"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    kotlinOptions { jvmTarget = "1.8" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
