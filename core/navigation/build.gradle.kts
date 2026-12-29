plugins {
    id("shellify.android.library")
}

android {
    namespace = "io.shellify.core.navigation"
}

dependencies {
    implementation(libs.androidx.core.ktx)
}
