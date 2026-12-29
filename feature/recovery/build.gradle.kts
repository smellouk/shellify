plugins {
    id("shellify.android.library")
    id("shellify.compose")
}

android { namespace = "io.shellify.feature.recovery" }

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:backup"))
    implementation(project(":core:locale"))
    implementation(project(":core:recovery"))
    implementation(project(":core:security"))
    implementation(project(":core:theme"))
    implementation(project(":core:ui"))

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
}
