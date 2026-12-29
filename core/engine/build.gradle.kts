plugins {
    id("shellify.android.library")
}

android {
    namespace = "io.shellify.core.engine"

    testOptions {
        unitTests {
            // Prevents android.util.Log.* from throwing "not mocked" in JVM unit tests.
            isReturnDefaultValues = true
        }
    }

    packaging {
        jniLibs {
            excludes += "**/libxul.so"
            excludes += "**/libmozglue.so"
            excludes += "**/liblgpllibs.so"
        }
    }
}

dependencies {
    implementation(project(":core:domain"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.webkit)
    implementation(libs.geckoview)
    implementation(libs.okhttp)
    implementation(libs.tor.android)
    // TorService controls the daemon with it.
    implementation(libs.jtorctl)
}


dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
