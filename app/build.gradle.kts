import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}
val mapboxAccessToken: String =
    localProperties.getProperty("MAPBOX_ACCESS_TOKEN")
        ?: System.getenv("MAPBOX_ACCESS_TOKEN")
        ?: ""

// Firma de release: por archivo (local.properties, no versionado) o por variables de entorno
// (CI). Sin ninguno de los dos, el release queda sin firmar en vez de fallar el build.
val releaseStoreFile: String? =
    localProperties.getProperty("RELEASE_STORE_FILE") ?: System.getenv("RELEASE_STORE_FILE")
val releaseStorePassword: String? =
    localProperties.getProperty("RELEASE_STORE_PASSWORD") ?: System.getenv("RELEASE_STORE_PASSWORD")
val releaseKeyAlias: String? =
    localProperties.getProperty("RELEASE_KEY_ALIAS") ?: System.getenv("RELEASE_KEY_ALIAS")
val releaseKeyPassword: String? =
    localProperties.getProperty("RELEASE_KEY_PASSWORD") ?: System.getenv("RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() && !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "cl.bovinoapp.rumboaustral"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "cl.bovinoapp.rumboaustral"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MAPBOX_ACCESS_TOKEN", "\"$mapboxAccessToken\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            optimization {
                // R8 rompe el SDK de Mapbox al minificar (IllegalAccessError en clases internas
                // de kotlin.text, por una fusion de clases entre kotlin-stdlib y Mapbox que el
                // consumer-proguard-rules de Mapbox no cubre). Esta es una app privada sin
                // distribucion en Play Store: no hay necesidad real de minificar, asi que se
                // desactiva en vez de perseguir reglas de ProGuard para un SDK de terceros.
                enable = false
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.location)
    implementation(libs.mapbox.maps.android)
    implementation(libs.coil.compose)
    implementation(libs.zxing.android.embedded)
    implementation(libs.zxing.core)
    implementation(libs.jts.core)
    testImplementation(libs.junit)
    // Implementación de XmlPullParser para JVM puro (sin Robolectric): permite probar AreaFileParser
    // en un test unitario normal, sin depender de android.util.Xml (no mockeado fuera del dispositivo).
    testImplementation("xmlpull:xmlpull:1.1.3.4d_b4_min")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}