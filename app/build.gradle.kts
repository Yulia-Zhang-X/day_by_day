import java.util.Properties

plugins { alias(libs.plugins.android); alias(libs.plugins.kotlin); alias(libs.plugins.kapt) }

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

android {
    namespace = "com.growtharchive"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.daybyday.archive"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get() }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
kapt { arguments { arg("room.schemaLocation", "$projectDir/schemas"); arg("room.incremental", "true") } }
dependencies {
    implementation("org.commonmark:commonmark:0.24.0")
    implementation(platform(libs.compose.bom)); implementation(libs.material); implementation(libs.icons)
    implementation("androidx.core:core-ktx:1.15.0"); implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7"); implementation(libs.activity); implementation(libs.nav); implementation(libs.lifecycle.vm); implementation(libs.lifecycle.runtime)
    implementation(libs.room.runtime); implementation(libs.room.ktx); kapt(libs.room.compiler)
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1"); implementation(libs.datastore); implementation(libs.coil); implementation(libs.coroutines)
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
