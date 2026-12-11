plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "design.ix.imudisplaypro"
    compileSdk = 34

    defaultConfig {
        applicationId = "design.ix.imudisplaypro"
        minSdk = 24
        targetSdk = 34
        versionCode = 40
        versionName = "0.34"
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// v0.27: Vosk – rozpoznawanie komend głosowych offline (PL/DE). „Code on the Go” pobierze biblioteki
// z Maven Central przy pierwszym budowaniu (potrzebny internet tylko wtedy).
// Modele: app/src/main/assets/vosk/pl, vosk/de (mowa) i vosk/spk (głos – kto mówi) – patrz VOSK_MODELE.txt.
// Kodek Opus (Concentus, czysta Java, licencja BSD) jest dołączony jako źródła w org/concentus.
dependencies {
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
}
