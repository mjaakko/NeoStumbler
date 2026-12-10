plugins { id("convention.kotlin-library") }

dependencies {
    api(platform(libs.okhttpBom))
    api(libs.okhttp)
}
