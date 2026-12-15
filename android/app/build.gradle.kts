import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val remoteOrigin = URI(providers.gradleProperty("tvRemoteOrigin")
    .orElse("https://tv-remote.invalid").get())
require(remoteOrigin.scheme == "https" && remoteOrigin.host != null &&
    remoteOrigin.rawUserInfo == null && remoteOrigin.rawQuery == null &&
    remoteOrigin.rawFragment == null && remoteOrigin.rawPath in listOf("", "/") &&
    (remoteOrigin.port == -1 || remoteOrigin.port in 1..65535)) {
    "tvRemoteOrigin must be a single HTTPS origin, such as https://remote.example.com"
}
val origin = "https://${remoteOrigin.host.lowercase()}" +
    if (remoteOrigin.port == -1 || remoteOrigin.port == 443) "" else ":${remoteOrigin.port}"

android {
    namespace = "com.eli.toddlertv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.eli.toddlertv"
        minSdk = 24
        targetSdk = 36
        versionCode = 11
        versionName = "2.5.1"
        buildConfigField("String", "REMOTE_ORIGIN", "\"$origin\"")
    }

    buildFeatures { buildConfig = true }
    kotlinOptions { jvmTarget = "1.8" }
}

dependencies {
    implementation("androidx.webkit:webkit:1.14.0")
    testImplementation("junit:junit:4.13.2")
}
