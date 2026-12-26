import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.google.services)
  alias(libs.plugins.hilt.android)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.hidaramusic.vqmtxr"
    minSdk = 24
    targetSdk = 36
    versionCode = 49
    versionName = "2.1.3"

    val builtInUpdateFeed = (System.getenv("UPDATE_FEED_URL")
      ?: "https://raw.githubusercontent.com/janiruhansaga/Music.app/main/update/version.json").replace("\"", "")
    val lrclibBaseUrl = (System.getenv("LRCLIB_BASE_URL")
      ?: "https://lrclib.net/").replace("\"", "")
    val driveFilesEndpoint = (System.getenv("DRIVE_FILES_ENDPOINT")
      ?: "https://www.googleapis.com/drive/v3/files").replace("\"", "")
    val driveUploadEndpoint = (System.getenv("DRIVE_UPLOAD_ENDPOINT")
      ?: "https://www.googleapis.com/upload/drive/v3/files").replace("\"", "")
    val activeApkSigningCertSha256 = providers
      .environmentVariable("ACTIVE_APK_SIGNING_CERT_SHA256")
      .orElse("")
      .get()
      .replace(Regex("[\\s\"\\\\:]+"), "")
      .uppercase()
    val releaseCertSha256 = providers
      .environmentVariable("RELEASE_SIGNING_CERT_SHA256")
      .orElse("")
      .get()
      .replace(Regex("[\\s\"\\\\:]+"), "")
      .uppercase()
    val updateManifestPublicKey = providers
      .environmentVariable("UPDATE_MANIFEST_PUBLIC_KEY")
      .orElse("")
      .get()
      .replace(Regex("-----BEGIN [A-Z0-9 ]+-----"), "")
      .replace(Regex("-----END [A-Z0-9 ]+-----"), "")
      .replace(Regex("[\\s\"\\\\]+"), "")
    val appCheckReleaseProvider = providers
      .environmentVariable("APPCHECK_RELEASE_PROVIDER")
      .orElse("recaptcha")
      .get()
      .replace("\"", "")
      .trim()
      .lowercase()

    buildConfigField("String", "UPDATE_FEED_URL", "\"$builtInUpdateFeed\"")
    buildConfigField("String", "LRCLIB_BASE_URL", "\"$lrclibBaseUrl\"")
    buildConfigField("String", "DRIVE_FILES_ENDPOINT", "\"$driveFilesEndpoint\"")
    buildConfigField("String", "DRIVE_UPLOAD_ENDPOINT", "\"$driveUploadEndpoint\"")
    buildConfigField("String", "ACTIVE_APK_SIGNING_CERT_SHA256", "\"$activeApkSigningCertSha256\"")
    buildConfigField("String", "RELEASE_SIGNING_CERT_SHA256", "\"$releaseCertSha256\"")
    buildConfigField("String", "UPDATE_MANIFEST_PUBLIC_KEY", "\"$updateManifestPublicKey\"")
    buildConfigField("String", "APPCHECK_RELEASE_PROVIDER", "\"$appCheckReleaseProvider\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      isDebuggable = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

@org.gradle.work.DisableCachingByDefault(
  because = "Validates required release active APK signing certificate pin without caching"
)
abstract class VerifyActiveApkSigningCertPinTask : DefaultTask() {
  @get:Input
  abstract val activeCertSha256: Property<String>

  @TaskAction
  fun verify() {
    val normalized = activeCertSha256.get().replace(Regex("[\\s\"\\\\:]+"), "").uppercase()
    if (!Regex("^[0-9A-F]{64}$").matches(normalized)) {
      throw GradleException(
        "Release build aborted (fail-closed): ACTIVE_APK_SIGNING_CERT_SHA256 must be a valid " +
          "64-hex SHA-256 certificate digest. Silent fallback to RELEASE_SIGNING_CERT_SHA256 is forbidden."
      )
    }
  }
}

val verifyReleaseActiveSigningCertPin = tasks.register<VerifyActiveApkSigningCertPinTask>(
  "verifyReleaseActiveSigningCertPin"
) {
  activeCertSha256.set(providers.environmentVariable("ACTIVE_APK_SIGNING_CERT_SHA256").orElse(""))
}

tasks.matching {
  it.name in setOf("preReleaseBuild", "packageRelease", "assembleRelease", "bundleRelease")
}.configureEach {
  dependsOn(verifyReleaseActiveSigningCertPin)
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.palette.ktx)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.coil.gif)

  // Dependency Injection (Hilt)
  implementation(libs.hilt.android)
  implementation(libs.androidx.hilt.navigation.compose)

  // Audio Playback, Background Service, Caching & Offline Downloads (Media3)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.exoplayer.dash)
  implementation(libs.androidx.media3.exoplayer.hls)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.datasource.okhttp)
  implementation(libs.androidx.media3.database)
  implementation(libs.androidx.media3.common)

  // On-device YouTube audio stream extraction (NewPipe Extractor)
  implementation(libs.newpipe.extractor)

  // Networking & Serialization
  implementation(libs.converter.moshi)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.guava)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.retrofit)

  // Firebase Auth, Firestore & Google Sign-In (Credential Manager)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.play.services.auth)

  // Location tracking for Bus/Train Stop Alarm
  implementation(libs.play.services.location)

  // Biometric vault lock, Android Keystore EncryptedSharedPreferences & Pure-Java Ed25519 (Tink 1.8.0)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.security.crypto)
  implementation(libs.tink.android)

  // Firebase AI Logic (Gemini) & Firebase App Check for AI Auto-Generated Story Lyrics
  implementation(libs.firebase.ai)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.playintegrity)
  debugImplementation(libs.firebase.appcheck.debug)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)

  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
  "ksp"(libs.hilt.compiler)
  "ksp"("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.21")
}

configurations.all {
  resolutionStrategy {
    force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.21")
  }
}
