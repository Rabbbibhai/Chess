plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun env(name: String): String = (System.getenv(name) ?: "").trim()

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toIntOrNull() ?: 1
val keystoreFile = rootProject.file("keystore/dawgit.jks")

android {
    namespace = "com.dawgit.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.dawgit.app"
        minSdk = 26
        targetSdk = 34
        versionCode = runNumber
        versionName = "1.0.$runNumber"

        // Same Supabase project as the other app. The anon key is public by design (RLS protects data).
        val supabaseUrl = env("SUPABASE_URL").ifBlank { "https://lnxybreoxrvbwlbepjsp.supabase.co" }
        val supabaseAnon = env("SUPABASE_ANON_KEY").ifBlank {
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImxueHlicmVveHJ2YndsYmVwanNwIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTUzMjAxOTUsImV4cCI6MjExMDg5NjE5NX0.N2RnLABMLf6l9UH_d_Vf8RXjWQX6cojOUX6272bXppQ"
        }
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnon\"")
    }

    if (keystoreFile.exists()) {
        signingConfigs {
            create("dawgit") {
                storeFile = keystoreFile
                storePassword = "dawgitkey123"
                keyAlias = "dawgit"
                keyPassword = "dawgitkey123"
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystoreFile.exists()) {
                signingConfigs.getByName("dawgit")
            } else {
                signingConfigs.getByName("debug")
            }
        }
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
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
