import com.android.SdkConstants
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.ResValue
import com.android.repository.Revision
import com.android.sdklib.BuildToolInfo
import com.mikepenz.aboutlibraries.plugin.DuplicateMode
import com.mikepenz.aboutlibraries.plugin.DuplicateRule
import tasks.BuildApks
import tasks.PatchAabNoSparseEncoding

plugins {
    id("convention.android-app")
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.aboutLibraries)
}

android {
    namespace = "xyz.malkki.neostumbler"

    signingConfigs {
        create("release") {
            storeFile = file("../keystore.jks")
            storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull
        }
    }

    defaultConfig {
        applicationId = "xyz.malkki.neostumbler"
        versionCode = 75
        versionName = "2.5.1"

        androidResources {
            // Configure supported languages here to avoid including incomplete translations in the
            // releases
            localeFilters +=
                listOf(
                    "en",
                    "cs",
                    "de",
                    "es",
                    "fi",
                    "fr",
                    "hu",
                    "it",
                    "iw",
                    "ja",
                    "kw",
                    "lt",
                    "nb-rNO",
                    "nl",
                    "pl",
                    "pt",
                    "pt-rBR",
                    "ru",
                    "sv",
                    "ta",
                    "th",
                    "uk",
                    "zh-rCN",
                    "zh-rTW",
                )
        }

        // Add supported locales to a build config field for the language picker UI
        buildConfigField(
            "String",
            "SUPPORTED_LOCALES",
            "\"" + androidResources.localeFilters.joinToString(",") + "\"",
        )
    }

    androidResources { generateLocaleConfig = true }

    bundle {
        // Don't split the app bundle by language, because we have an in-app language switcher which
        // needs all languages to be available
        language { enableSplit = false }
    }

    buildTypes {
        getByName("debug") { applicationIdSuffix = ".dev" }

        getByName("release") {
            signingConfig = signingConfigs.getByName("release")

            isDebuggable = false

            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )

            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        }
    }

    flavorDimensions +=
        listOf(
            // Whether the flavor includes non-free components such as Google Play Services
            "nonfreeComponents",
            // Whether the flavor is compatible with Google Play policies
            "gplayCompatible",
        )

    productFlavors {
        // fdroid build flavor must not include any nonfree components
        create("fdroid") {
            dimension = "nonfreeComponents"

            applicationId = defaultConfig.applicationId + ".fdroid"
        }
        // full build flavor can include nonfree components such as Google Play Services
        create("full") {
            dimension = "nonfreeComponents"
            isDefault = true

            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
        }

        // Default build flavor which doesn't need to be compatible with Google Play Policies
        create("default") {
            dimension = "gplayCompatible"
            isDefault = true
        }

        create("gplay") {
            dimension = "gplayCompatible"

            applicationId = defaultConfig.applicationId + ".gplay"
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        resValues = true
    }

    packaging {
        resources {
            // Licenses
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/**/LICENSE.txt"
            // OSGI and GraalVM metadata not needed on Android
            excludes += "/META-INF/**/OSGI-INF/*"
            excludes += "/META-INF/native-image/**/*"
            // https://github.com/Kotlin/kotlinx.coroutines#avoiding-including-the-debug-infrastructure-in-the-resulting-apk
            excludes += "DebugProbesKt.bin"
        }

        jniLibs {
            /**
             * Don't strip debug symbols to keep builds reproducible as the NDK is not available in
             * GitHub Actions.
             *
             * See https://github.com/mjaakko/NeoStumbler/issues/1385
             */
            keepDebugSymbols += "**/*.so"
        }
    }

    splits {
        abi {
            isEnable = project.hasProperty("enableAbiSplit")

            reset()
            include("armeabi-v7a", "arm64-v8a")

            isUniversalApk = true
        }
    }

    lint {
        checkReleaseBuilds = false

        lintConfig = projectDir.resolve("lint.xml")
    }

    testOptions { unitTests { isReturnDefaultValues = true } }
}

androidComponents {
    onVariants { variant ->
        if (variant.debuggable) {
            variant.resValues.put(
                variant.makeResValueKey("string", "app_name"),
                ResValue("NS (${variant.flavorName})"),
            )
        }

        if (variant.productFlavors.any { it.second == "gplay" }) {
            variant.sources.assets!!.addGeneratedSourceDirectory(copyPrivacyPolicy) { task ->
                task.outputDirectory
            }
        }
    }

    beforeVariants { variant ->
        val flavorByDimension = variant.productFlavors.toMap()

        if (
            flavorByDimension["nonfreeComponents"] == "fdroid" &&
                flavorByDimension["gplayCompatible"] == "gplay"
        ) {
            // fdroid variant does not have to be compliant with Google Play policies, so let's
            // disable the variant
            variant.enable = false
        }
    }
}

abstract class CopyPrivacyPolicy @Inject constructor(private val fs: FileSystemOperations) :
    DefaultTask() {
    @get:InputFile abstract val privacyPolicy: RegularFileProperty

    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        fs.copy {
            from(privacyPolicy)
            into(outputDirectory)
        }
    }
}

val copyPrivacyPolicy =
    tasks.register<CopyPrivacyPolicy>("copyPrivacyPolicy") {
        privacyPolicy = isolated.rootProject.projectDirectory.file("docs/privacy_policy.md")
        outputDirectory = layout.buildDirectory.dir("privacypolicy")
    }

val aapt2ExecutableProvider =
    project.extensions
        .getByType(AndroidComponentsExtension::class.java)
        .sdkComponents
        .sdkDirectory
        .map { sdkDir ->
            val buildToolsDir =
                sdkDir.asFile
                    .toPath()
                    .resolve(SdkConstants.FD_BUILD_TOOLS)
                    .resolve(SdkConstants.CURRENT_BUILD_TOOLS_VERSION)

            file(
                BuildToolInfo.fromStandardDirectoryLayout(
                        Revision.parseRevision(SdkConstants.CURRENT_BUILD_TOOLS_VERSION),
                        buildToolsDir,
                    )
                    .getPath(BuildToolInfo.PathId.AAPT2)
            )
        }

val patchAab =
    /**
     * AGP enables sparse encoding by default. This causes the APK set to contain APKs where target
     * SDK is lower than the one required by Accrescent. The workaround for this is to patch
     * BuildConfig in the .aab file so that the APK set won't use sparse encoding.
     */
    tasks.register<PatchAabNoSparseEncoding>("patchAab") {
        // Add bundle task as a dependency because it doesn't define its outputs correctly
        dependsOn(tasks.named("bundleFullDefaultRelease"))

        aabFile.set(
            layout.buildDirectory.file(
                "outputs/bundle/fullDefaultRelease/app-full-default-release.aab"
            )
        )
        patchedAabFile.set(
            layout.buildDirectory.file(
                "outputs/bundle/fullDefaultRelease/app-full-default-release-patch.aab"
            )
        )
    }

tasks.register<BuildApks>("buildAccrescentApks") {
    aapt2Executable = aapt2ExecutableProvider

    aabFile = patchAab.map { it.outputs.files.singleFile }

    keyStoreFile.set(isolated.rootProject.projectDirectory.file("keystore.jks"))
    keyStorePassword.set(providers.environmentVariable("SIGNING_STORE_PASSWORD"))
    keyAlias.set(providers.environmentVariable("SIGNING_KEY_ALIAS"))
    keyPassword.set(providers.environmentVariable("SIGNING_KEY_PASSWORD"))

    apksFile.set(layout.buildDirectory.file("neostumbler-fullDefault.apks"))
}

tasks.register("printVersionName") {
    val versionName = android.defaultConfig.versionName

    doLast { println(versionName) }
}

tasks.register("printVersionCode") {
    val versionCode = android.defaultConfig.versionCode

    doLast { println(versionCode) }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
        freeCompilerArgs.add("-opt-in=androidx.compose.foundation.ExperimentalFoundationApi")
    }
}

aboutLibraries {
    offlineMode = true

    library {
        duplicationMode = DuplicateMode.MERGE
        duplicationRule = DuplicateRule.GROUP
    }
}

dependencies {
    implementation(project(":libs:geography"))
    implementation(project(":libs:ichnaea"))
    implementation(project(":libs:executors"))
    implementation(project(":libs:coroutine-broadcast-receiver"))

    implementation(project(":app:core:domain"))
    implementation(project(":app:core:domain:mapper:android-location"))
    implementation(project(":app:core:network"))
    implementation(project(":app:core:scan-common"))

    implementation(project(":app:data:crashlog:android"))

    implementation(project(":app:data:emitter:android"))

    implementation(project(":app:data:airpressure:android"))
    implementation(project(":app:data:battery:android"))
    implementation(project(":app:data:thermal:android"))

    implementation(project(":app:data:geocoder:android"))

    implementation(project(":app:data:location:android"))
    "fullImplementation"(project(":app:data:location:googleplay"))

    implementation(project(":app:data:settings:android-datastore"))

    implementation(project(":app:data:restricted-areas:android-datastore"))

    implementation(project(":app:data:reports:room"))

    implementation(project(":app:data:movement:android"))
    implementation(project(":app:data:movement:location-based"))

    implementation(project(":app:feature:export:infra:android"))
    implementation(project(":app:feature:export:service"))
    implementation(project(":app:feature:ichnaea-upload:infra:android"))
    implementation(project(":app:feature:ichnaea-upload:service"))
    implementation(project(":app:feature:active-scan:infra:android"))
    implementation(project(":app:feature:active-scan:service"))

    implementation(platform(libs.koinBom))
    implementation(libs.koinCore)
    implementation(libs.koinAndroid)
    implementation(libs.koinAndroidxCompose)

    implementation(libs.androidx.collection)

    implementation(libs.androidx.browser)

    implementation(libs.androidx.core)
    implementation(libs.androidx.activityCompose)

    implementation(libs.androidx.appcompat)

    implementation(libs.androidx.splashscreen)

    implementation(libs.bundles.androidxLifecycle)

    implementation(libs.androidx.pagingCommon)
    implementation(libs.androidx.pagingCompose)

    implementation(libs.bundles.androidxNavigation)

    val composeBom = platform(libs.androidx.composeBom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.composeUi)
    implementation(libs.androidx.composeUiGraphics)
    implementation(libs.androidx.composeUiToolingPreview)

    debugImplementation(libs.androidx.composeUiTooling)
    debugRuntimeOnly(libs.androidx.composeUiTestManifest)

    implementation(libs.androidx.composeMaterial3)
    implementation(libs.androidx.composeMaterial3AdaptiveNavigationSuite)

    androidTestImplementation(libs.androidx.composeUiTestJunit)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.testJunit)
    androidTestImplementation(libs.androidx.testRules)
    androidTestRuntimeOnly(libs.androidx.testEspresso)

    implementation(platform(libs.kotlinx.coroutinesBom))
    implementation(libs.kotlinx.coroutinesCore)
    runtimeOnly(libs.kotlinx.coroutinesAndroid)
    "fullImplementation"(libs.kotlinx.coroutinesPlayServices)

    testImplementation(libs.kotlinx.coroutinesTest)
    androidTestImplementation(libs.kotlinx.coroutinesTest)

    "fullImplementation"(libs.playservices.location)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.work)

    implementation(libs.timber)

    implementation(platform(libs.okhttpBom))
    implementation(libs.okhttp)
    implementation(libs.okhttpCoroutines)
    implementation(libs.okhttpLoggingInterceptor)
    testImplementation(libs.okhttpMockWebServer)

    implementation(libs.kotlinx.serializationJson)

    implementation(libs.mapLibre)

    implementation(libs.geohex)

    implementation(libs.bundles.vico)

    implementation(libs.bundles.aboutLibraries)

    "gplayImplementation"(libs.bundles.multiplatformMarkdownRenderer)

    "gplayImplementation"(libs.play.review)
    "gplayImplementation"(libs.play.reviewKtx)

    "fullImplementation"(libs.playservices.cronet)
    "fullImplementation"(libs.cronetOkhttp)

    testImplementation(libs.mockitoKotlin)
    testImplementation(testFixtures(project(":app:core:domain")))
    testImplementation(testFixtures(project(":app:data:settings:api")))
}

// These dependencies cause issues when using Gradle 9.3.0+ for some reason
// -> let's force a version that works
configurations.configureEach {
    resolutionStrategy {
        force("androidx.concurrent:concurrent-futures:1.3.0")
        force("androidx.concurrent:concurrent-futures-ktx:1.3.0")
    }
}

dependencyAnalysis {
    issues {
        onIncorrectConfiguration {
            /**
             * These dependencies are only used in the gplay variant. DAGP doesn't seem to detect
             * them correctly and wants to move them to the 'fullGplayDebugImplementation'
             * configuration
             */
            exclude(
                libs.multiplatformMarkdownRendererAndroid,
                libs.play.review,
                libs.play.reviewKtx,
            )
        }
    }
}
