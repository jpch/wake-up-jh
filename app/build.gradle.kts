import java.security.MessageDigest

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
    defaultConfig { applicationId = "app.wakeupjh"; minSdk = 26; targetSdk = 37; versionCode = 8; versionName = "0.1.7" }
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
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("fixedRelease")
        }
    }
    lint { abortOnError = true; warningsAsErrors = false }
}
val rootEncoderVersion = "2.8.1"
// SHA-256 of the exact AARs published for $rootEncoderVersion (JitPack Gradle module metadata, verified at pin time).
val pinnedAarSha256 = mapOf(
    "encoder" to "75946e4fe894eda02bab6cbbd8beb766b5f614710a7b0e2d8a9ab6832d375df6",
    "common" to "e3b36d6077a5e79326d6366d56c407f6f01f7f45bc114018a6be4974c15201a2",
)
dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("androidx.camera:camera-camera2:1.5.1")
    implementation("androidx.camera:camera-lifecycle:1.5.1")
    implementation("androidx.camera:camera-view:1.5.1")
    implementation("androidx.security:security-crypto:1.1.0")
    // RootEncoder (Apache-2.0): hardware H.264 encoder only. Ktor is used solely by RootEncoder's
    // client sockets, which this app never loads; excluded to keep network code out of the APK.
    implementation("com.github.pedroSG94.RootEncoder:encoder:$rootEncoderVersion") { exclude(group = "io.ktor") }
    testImplementation("junit:junit:4.13.2")
}

// Supply chain: fail the build if a RootEncoder artifact differs from the pinned checksum.
val verifyPinnedArtifacts = tasks.register("verifyPinnedArtifacts") {
    val artifacts = configurations.getByName("debugRuntimeClasspath").incoming.artifactView {
        attributes { attribute(Attribute.of("artifactType", String::class.java), "aar") }
    }.artifacts
    doLast {
        val seen = mutableSetOf<String>()
        artifacts.forEach { artifact ->
            val id = artifact.id.componentIdentifier as? org.gradle.api.artifacts.component.ModuleComponentIdentifier ?: return@forEach
            if (id.group != "com.github.pedroSG94.RootEncoder") return@forEach
            val expected = pinnedAarSha256[id.module] ?: throw GradleException("Unpinned RootEncoder module ${id.module}")
            if (id.version != rootEncoderVersion) throw GradleException("Unexpected RootEncoder version ${id.version}")
            val actual = MessageDigest.getInstance("SHA-256").digest(artifact.file.readBytes()).joinToString("") { "%02x".format(it) }
            if (actual != expected) throw GradleException("Checksum mismatch for ${id.module}: $actual")
            seen += id.module
        }
        if (seen != pinnedAarSha256.keys) throw GradleException("RootEncoder artifacts checked: $seen")
    }
}
tasks.named("preBuild") { dependsOn(verifyPinnedArtifacts) }

// Machine-readable runtime inventory for the security gate (no credentials).
tasks.register("dependencyInventory") {
    doLast {
        val output = layout.buildDirectory.file("reports/runtime-dependencies.txt").get().asFile
        output.parentFile.mkdirs()
        output.writeText(configurations.getByName("debugRuntimeClasspath").resolvedConfiguration.resolvedArtifacts
            .map { "${it.moduleVersion.id.group}:${it.name}:${it.moduleVersion.id.version}" }.distinct().sorted().joinToString("\n"))
    }
}
