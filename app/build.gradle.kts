import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseName = providers.gradleProperty("shiftcueVersionName").getOrElse("1.1.0")
val releaseCode = providers.gradleProperty("shiftcueVersionCode").getOrElse("3").toInt()
require(releaseCode in 1..2_100_000_000) { "Invalid shiftcueVersionCode" }
require(releaseName.isNotBlank()) { "Empty shiftcueVersionName" }

tasks.register("printReleaseVersion") {
    val version = releaseName
    doLast { println(version) }
}

// Never fall back to a debug key. A partial signing environment is a configuration error.
val signingInputs = listOf("KEYSTORE_PATH", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { providers.environmentVariable("SHIFTCUE_$it").orNull }
val signRelease = signingInputs.values.any { !it.isNullOrBlank() }
if (signRelease) {
    require(signingInputs.values.all { !it.isNullOrBlank() }) { "Incomplete ShiftCue signing environment" }
}

android {
    namespace = "io.github.lumenridge.shiftcue"
    compileSdk = 36
    // Keep dependency locales from winning over the user's next supported choice.
    androidResources.localeFilters += setOf("en", "zh-rCN", "ja")
    bundle.language.enableSplit = false
    defaultConfig {
        applicationId = namespace
        minSdk = 31
        targetSdk = 36
        versionCode = releaseCode
        versionName = releaseName
    }
    if (signRelease) {
        signingConfigs.create("official") {
            val externalStore = File(requireNotNull(signingInputs["KEYSTORE_PATH"]))
            require(externalStore.isAbsolute && externalStore.isFile &&
                !externalStore.canonicalFile.startsWith(rootDir.canonicalFile)) {
                "A signing store outside the checkout is required"
            }
            storeFile = externalStore
            storeType = "JKS"
            storePassword = signingInputs["KEYSTORE_PASSWORD"]
            keyAlias = signingInputs["KEY_ALIAS"]
            keyPassword = signingInputs["KEY_PASSWORD"]
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signRelease) signingConfig = signingConfigs.getByName("official")
        }
    }
    val calendars = rootProject.file("calendars")
    sourceSets["main"].assets.srcDir(calendars)
    sourceSets["test"].resources.srcDir(calendars)
    testOptions.unitTests.isIncludeAndroidResources = true
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The normal host test gate examines both merged manifests, including transitive permissions.
androidComponents.onVariants { variant ->
    val inputName = "${variant.name}Manifest"
    val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    tasks.withType<Test>().configureEach {
        if (name == "testDebugUnitTest" || name == "testReleaseUnitTest") {
            systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            inputs.file(manifest).withPropertyName(inputName)
            doFirst { systemProperty(inputName, manifest.get().asFile.absolutePath) }
        }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.9.3")
    testImplementation("junit:junit:4.13.2")
}
