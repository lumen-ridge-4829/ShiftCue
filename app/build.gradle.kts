import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.lumenridge.shiftcue"
    compileSdk = 36
    defaultConfig {
        applicationId = namespace
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0-dev"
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

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    tasks.withType<Test>().configureEach {
        if (name == "testDebugUnitTest") {
            systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            inputs.file(manifest)
            doFirst { systemProperty("mergedManifest", manifest.get().asFile.absolutePath) }
        }
    }
}

dependencies {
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
