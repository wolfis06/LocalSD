plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Istege bagli: ./gradlew assembleDebug -PARM_ARCH=armv8.2-a+dotprod+i8mm+fp16
val armArch: String? = providers.gradleProperty("ARM_ARCH").orNull

android {
    namespace = "com.localsd.app"
    compileSdk = 34
    ndkVersion = "26.1.10909125"

    defaultConfig {
        applicationId = "com.localsd.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DANDROID_PLATFORM=android-29",
                    "-DCMAKE_BUILD_TYPE=Release"
                )
                cppFlags += listOf("-O3")
                if (!armArch.isNullOrBlank()) {
                    arguments += "-DLOCALSD_ARM_ARCH=$armArch"
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Kolay kurulum icin release da debug anahtariyla imzalanir.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            // Yerel kutuphaneler sikistirilmadan paketlenir (daha hizli yukleme).
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
