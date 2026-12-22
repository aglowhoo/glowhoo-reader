import java.util.Properties

// 署名の鍵。鍵とパスワードはプロジェクトの外（ホームの .glowhoo-signing）に置き、tools/make-release-key.ps1 で作る。
// ある間は debug も release も同じ鍵で署名する（普段入れている debug 版と Release の APK を、同じアプリとして上書きできるように）。
// ない間は、debug はこのパソコンのデバッグ用の鍵、release は署名なしになる
val releaseSigning = File(System.getProperty("user.home"), ".glowhoo-signing/signing.properties")

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// アプリのバージョン（メジャー.マイナー）。アップデートのたびに、どちらかを上げる（決まりは CLAUDE.md の「バージョン」）。
// versionCode はここから自動で決まる（メジャー×100＋マイナー。マイナーは 99 まで）
val versionMajor = 3
val versionMinor = 17

android {
    namespace = "com.glowhoo.glowhooreader"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.glowhoo.glowhooreader"
        // Android 13 から（2026-12-15 に 15 から広げた。13 のタブレットでも読むため）
        minSdk = 33
        targetSdk = 35
        versionCode = versionMajor * 100 + versionMinor
        versionName = "$versionMajor.$versionMinor"
    }

    signingConfigs {
        if (releaseSigning.isFile) {
            create("release") {
                val p = Properties().apply { releaseSigning.inputStream().use(::load) }
                storeFile = File(releaseSigning.parentFile, p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        release {
            // コードの縮小はしない（本の画面とのやりとりやドライブの部品が、名前で呼ばれるため）
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    // パソコンで動かすテスト（同期の合わせ方）では、Android の部品は何もしないものとして扱う
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.play.services.auth)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
