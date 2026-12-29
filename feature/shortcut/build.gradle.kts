plugins {
    id("shellify.android.library")
    id("shellify.compose")
}
android { namespace = "io.shellify.feature.shortcut" }
dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:locale"))
    implementation(project(":core:security"))
    implementation(project(":core:shortcut"))
    implementation(project(":core:theme"))
    implementation(project(":core:ui"))
    implementation(project(":feature:webview"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
}
