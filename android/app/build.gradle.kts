plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from repo secrets via environment variables (see .github/workflows/android.yml).
// The key is never in this public repo. A local build without them falls back to your own debug key.
val ksPath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "com.jbecher.vanish"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jbecher.vanish"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        if (ksPath != null) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (ksPath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

// The data broker tool ships inside the app unchanged: tool/ is copied in as the Python package "fdbtool".
// Only the code and its public lists are copied; nothing from data/ (your personal data) is ever included.
val toolPython = layout.buildDirectory.dir("tool-python")
val syncTool by tasks.registering(Sync::class) {
    from(rootProject.file("../tool")) { include("*.py", "*.json", "LICENSE") }
    from(resources.text.fromString("")) { rename { "__init__.py" } }
    into(toolPython.map { it.dir("fdbtool") })
}
tasks.configureEach {
    if (name.contains("Python", ignoreCase = true) && name != "syncTool") dependsOn(syncTool)
}

chaquopy {
    defaultConfig {
        version = "3.12"
        extractPackages("fdbtool") // the tool reads its lists next to its own file
        pyc { src = false }
    }
    sourceSets {
        getByName("main") { srcDir(toolPython) }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
