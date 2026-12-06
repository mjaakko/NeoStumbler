plugins { id("convention.kotlin-library") }

dependencies {
    implementation(libs.fastcsv)
    implementation(libs.commons.io)

    api(platform(libs.kotlinx.coroutinesBom))
    api(libs.kotlinx.coroutinesCore)

    api(project(":app:data:reports:api"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutinesTest)
}
