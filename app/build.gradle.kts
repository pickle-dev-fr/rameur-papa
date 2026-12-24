plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val cleSignature: String? = System.getenv("SIGNATURE_FICHIER")

android {
    namespace = "fr.pickledev.rameur"
    compileSdk = 36
    defaultConfig {
        applicationId = "fr.pickledev.rameur"
        minSdk = 28
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.$versionCode"
    }
    signingConfigs {
        if (cleSignature != null) create("perso") {
            storeFile = file(cleSignature)
            storePassword = System.getenv("SIGNATURE_MOT_DE_PASSE")
            keyAlias = "rameur"
            keyPassword = System.getenv("SIGNATURE_MOT_DE_PASSE")
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.findByName("perso") ?: signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.google.android.gms:play-services-auth:21.4.0")
    testImplementation("junit:junit:4.13.2")
}
