plugins { id("convention.android-library") }

android { namespace = "xyz.malkki.neostumbler.export" }

dependencies {
    api(project(":app:feature:export:infra:api"))
    implementation(project(":app:feature:export:service"))

    api(libs.androidx.work)

    implementation(libs.androidx.core)

    api(platform(libs.koinBom))
    api(libs.koinCore)

    implementation(libs.timber)
}
