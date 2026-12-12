import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val remoteOrigin = URI(providers.gradleProperty("rokuRemoteOrigin")
    .orElse("https://roku-remote.invalid").get())
require(remoteOrigin.scheme == "https" && remoteOrigin.host != null &&
    remoteOrigin.rawUserInfo == null && remoteOrigin.rawQuery == null &&
    remoteOrigin.rawFragment == null && remoteOrigin.rawPath in listOf("", "/") &&
    (remoteOrigin.port == -1 || remoteOrigin.port in 1..65535)) {
    "rokuRemoteOrigin must be a single HTTPS origin, such as https://remote.example.com"
}
val origin = "https://${remoteOrigin.host.lowercase()}" +
    if (remoteOrigin.port == -1 || remoteOrigin.port == 443) "" else ":${remoteOrigin.port}"

android {
    namespace = "com.eli.rokucontrol.hosted"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.eli.rokucontrol.hosted"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "1.3.0"
        buildConfigField("String", "REMOTE_ORIGIN", "\"$origin\"")
    }

    buildFeatures { buildConfig = true }
    kotlinOptions { jvmTarget = "1.8" }
}

dependencies {
    implementation("androidx.webkit:webkit:1.14.0")
}
