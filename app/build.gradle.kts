plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.me.usageloggerpro"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.me.usageloggerpro"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "2.0"
    }
    signingConfigs {
        create("fixed") {
            storeFile = file("my.jks")
            storePassword = "mykey1234"
            keyAlias = "mykey"
            keyPassword = "mykey1234"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.9.0")
}
