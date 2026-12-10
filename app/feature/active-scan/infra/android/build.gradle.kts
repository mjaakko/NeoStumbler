plugins { id("convention.android-library") }

android { namespace = "xyz.malkki.neostumbler.activescan" }

dependencies {
    api(project(":app:feature:active-scan:infra:api"))
    implementation(project(":app:feature:active-scan:service"))

    api(project(":libs:coroutine-service"))

    implementation(libs.androidx.core)

    implementation(platform(libs.koinBom))
    implementation(libs.koinCore)
    implementation(libs.koinAndroid)

    implementation(libs.timber)
}
