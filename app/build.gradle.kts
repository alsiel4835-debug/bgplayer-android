plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.bgplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.bgplayer"
        minSdk = 26
        targetSdk = 34
        // GitHubでビルドした回数を版番号にする（毎回1つずつ増えるので、上書き更新できる）
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.3"
    }

    // app/debug.keystore があれば、毎回その同じ鍵で署名する。鍵が同じなら、アンインストールせずに上書き更新できる
    // （まだ置かれていないときは、今までどおりビルドごとの鍵になる）
    signingConfigs {
        getByName("debug") {
            val ks = file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    // 変更メモ（CHANGELOG.md）をアプリに入れて、設定の「変更点を見る」で読めるようにする
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/changelog"))

    buildTypes {
        release {
            isMinifyEnabled = false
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

val copyChangelog by tasks.registering(Copy::class) {
    from(rootProject.file("CHANGELOG.md"))
    into(layout.buildDirectory.dir("generated/changelog"))
}
tasks.named("preBuild") { dependsOn(copyChangelog) }

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("androidx.palette:palette:1.0.0")
}
