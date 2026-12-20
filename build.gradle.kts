plugins {
    id("com.android.application") version "9.4.0"
}

android {
    namespace = "music.nullbeat.mochy"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        targetSdk = 37
    }
    buildTypes.named("release") {
        isMinifyEnabled = false
        signingConfig = signingConfigs.getByName("debug")
    }
    signingConfigs.getByName("debug") {
        enableV1Signing = true
        enableV2Signing = true
    }
}

dependencies {
    implementation("com.github.realidkroo.mochypck:bridge:1.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}
