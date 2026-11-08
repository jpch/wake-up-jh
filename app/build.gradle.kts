plugins { id("com.android.application") }

// No release secret is needed for PR/debug/unsigned builds. Never fall back to debug signing.
val releaseSigningNames = listOf("SIGNING_KEYSTORE_PATH", "SIGNING_STORE_PASSWORD", "SIGNING_KEY_ALIAS", "SIGNING_KEY_PASSWORD")
val releaseSigningValues = releaseSigningNames.associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = releaseSigningValues.values.all { !it.isNullOrBlank() }
if ((releaseSigningValues.values.any { !it.isNullOrBlank() } || providers.environmentVariable("SIGNING_REQUIRED").orNull == "true") && !hasReleaseSigning) {
    throw GradleException("Incomplete release signing environment; refusing to sign or publish.")
}
android {
    namespace = "app.wakeupjh"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig { applicationId = "app.wakeupjh"; minSdk = 26; targetSdk = 37; versionCode = 4; versionName = "0.1.3" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    signingConfigs {
        if (hasReleaseSigning) {
            create("fixedRelease") {
                storeFile = file(releaseSigningValues.getValue("SIGNING_KEYSTORE_PATH")!!)
                storeType = "PKCS12"
                storePassword = releaseSigningValues.getValue("SIGNING_STORE_PASSWORD")
                keyAlias = releaseSigningValues.getValue("SIGNING_KEY_ALIAS")
                keyPassword = releaseSigningValues.getValue("SIGNING_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("fixedRelease")
        }
    }
    lint { abortOnError = true; warningsAsErrors = false }
}
dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("androidx.camera:camera-camera2:1.5.1")
    implementation("androidx.camera:camera-lifecycle:1.5.1")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    testImplementation("junit:junit:4.13.2")
}

// Machine-readable runtime inventory for the security gate (no credentials).
tasks.register("dependencyInventory") {
    doLast {
        val output = layout.buildDirectory.file("reports/runtime-dependencies.txt").get().asFile
        output.parentFile.mkdirs()
        output.writeText(configurations.getByName("debugRuntimeClasspath").resolvedConfiguration.resolvedArtifacts
            .map { "${it.moduleVersion.id.group}:${it.name}:${it.moduleVersion.id.version}" }.distinct().sorted().joinToString("\n"))
    }
}
