plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.student_wallet.feature.transaction"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    // Keep the optional Android 13 host benchmarks out of the default JVM/CI suite.
    if (providers.gradleProperty("ledgerHost").isPresent) {
        sourceSets { getByName("test").kotlin.directories.add("src/hostTest/java") }
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.all {
            it.testLogging.showStandardStreams = true
            it.maxHeapSize = "768m"
        }
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime.ktx)
    ksp(libs.androidx.room.compiler)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    if (providers.gradleProperty("ledgerHost").isPresent) {
        testImplementation("org.robolectric:robolectric:4.16.1")
        testImplementation(libs.androidx.compose.ui.test.junit4)
    }
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
