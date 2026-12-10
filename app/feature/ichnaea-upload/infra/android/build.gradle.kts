plugins { id("convention.android-library") }

android { namespace = "xyz.malkki.neostumbler.ichnaeaupload" }

dependencies {
    api(project(":app:feature:ichnaea-upload:infra:api"))

    implementation(project(":app:feature:ichnaea-upload:service"))
    implementation(project(":app:data:settings:api"))
    implementation(project(":app:data:reports:api"))
    implementation(project(":app:core:network"))

    api(libs.androidx.work)

    implementation(libs.androidx.core)

    api(platform(libs.koinBom))
    api(libs.koinCore)

    implementation(libs.timber)
}
