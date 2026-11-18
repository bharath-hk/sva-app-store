plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val storeApplicationId = providers.gradleProperty("STORE_APPLICATION_ID").get()
val catalogUrl = providers.gradleProperty("STORE_CATALOG_URL").get()
// CI passes -PVERSION_CODE=<run number> so every build installs over the previous one.
val buildNumber = providers.gradleProperty("VERSION_CODE").getOrElse("1").toInt()
val buildName = providers.gradleProperty("VERSION_NAME").getOrElse("1.0.$buildNumber")
val keystorePath: String? = System.getenv("STORE_KEYSTORE_PATH")

android {
    namespace = "com.bharathhk.sva"
    compileSdk = 35

    defaultConfig {
        applicationId = storeApplicationId
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = buildName
        buildConfigField("String", "CATALOG_URL", "\"$catalogUrl\"")
    }

    signingConfigs {
        // The release key comes from CI secrets. Keep the same key forever:
        // a different key means testers must uninstall the store to update it.
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("STORE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("STORE_KEY_ALIAS")
                keyPassword = System.getenv("STORE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("io.coil-kt:coil-compose:2.7.0")
}
