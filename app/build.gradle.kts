plugins { id("com.android.application") }
android {
    namespace = "app.wakeupjh"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig { applicationId = "app.wakeupjh"; minSdk = 26; targetSdk = 37; versionCode = 3; versionName = "0.1.2" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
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
