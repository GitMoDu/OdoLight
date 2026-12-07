import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.legacy.kapt)
}

android {
    namespace = "com.dogecoding.homelight"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.dogecoding.homelight"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.2.0"

        // Optional cloud OAuth credentials are intentionally gitignored so private keys are not
        // committed to the public HomeLight repo. The app builds and runs all local & optical
        // odometry features without them; see Android/HomeLight/README.md and config-templates/.
        val properties = Properties()
        val localPropertiesFile = project.rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            localPropertiesFile.inputStream().use { properties.load(it) }
        }
        val msalPath = properties.getProperty("msal.path") ?: "/placeholder"
        manifestPlaceholders["msalPath"] = msalPath

        val googleConfigFile = file("src/main/assets/google-services.json")
        val oneDriveConfigFile = file("src/main/res/raw/auth_config_single_account.json")

        val cloudConfigWarnings = buildList {
            if (!googleConfigFile.exists()) {
                add("Missing app/src/main/assets/google-services.json (Google Drive)")
            } else {
                val googleText = googleConfigFile.readText()
                if (googleText.contains("\"installed\"") && !googleText.contains("\"web\"")) {
                    add(
                        "app/src/main/assets/google-services.json uses \"installed\" instead of \"web\" — " +
                            "Credential Manager requires the Web OAuth Client ID ({\"web\":{\"client_id\":\"...\"}})"
                    )
                }
            }
            if (!oneDriveConfigFile.exists()) {
                add("Missing app/src/main/res/raw/auth_config_single_account.json (OneDrive)")
            } else {
                val oneDriveText = oneDriveConfigFile.readText()
                if (!oneDriveText.contains("\"account_mode\"")) {
                    add(
                        "app/src/main/res/raw/auth_config_single_account.json is missing \"account_mode\": \"SINGLE\" " +
                            "(Azure Portal's default snippet omits it; MSAL SingleAccount will fail without it)"
                    )
                }
            }
            if (msalPath == "/placeholder") {
                add("Missing local.properties -> msal.path (OneDrive redirect hash)")
            }
        }
        if (cloudConfigWarnings.isNotEmpty()) {
            logger.warn(
                "HomeLight: Optional cloud sync config warnings:\n  - " +
                    cloudConfigWarnings.joinToString("\n  - ") +
                    "\nLocal lamp & optical odometry features will still build and work normally. " +
                    "Copy templates from Android/HomeLight/config-templates/ (see Android/HomeLight/README.md) to enable cloud sync."
            )
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        resources {
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/NOTICE.txt"
            excludes += "META-INF/NOTICE.md"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    implementation("com.dogecoding:android-embedded")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.concurrent.futures.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    add("kapt", libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
