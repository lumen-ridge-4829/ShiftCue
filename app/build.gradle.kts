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
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    tasks.withType<Test>().configureEach {
        if (name == "testDebugUnitTest") {
            inputs.file(manifest)
            doFirst { systemProperty("mergedManifest", manifest.get().asFile.absolutePath) }
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3:1.4.0")
    testImplementation("junit:junit:4.13.2")
}
