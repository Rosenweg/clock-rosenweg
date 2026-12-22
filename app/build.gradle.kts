import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    // Push (FCM): app/google-services.json aus dem gemeinsamen Firebase-Projekt rosenweg-4303 (Release + .debug)
    alias(libs.plugins.googleServices)
}

val keystorePropertiesFile: File = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

fun hasSigningVars(): Boolean {
    return providers.environmentVariable("SIGNING_KEY_ALIAS").orNull != null
            && providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull != null
            && providers.environmentVariable("SIGNING_STORE_FILE").orNull != null
            && providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull != null
}

base {
    val versionCode = project.property("VERSION_CODE").toString().toInt()
    archivesName = "clock-$versionCode"
}

android {
    compileSdk {
        version = release(project.libs.versions.app.build.compileSDKVersion.get().toInt()) {
            minorApiLevel = project.libs.versions.app.build.compileSDKMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = project.property("APP_ID").toString()
        minSdk = project.libs.versions.app.build.minimumSDK.get().toInt()
        targetSdk = project.libs.versions.app.build.targetSDK.get().toInt()
        versionName = project.property("VERSION_NAME").toString()
        versionCode = project.property("VERSION_CODE").toString().toInt()
        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            register("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        } else if (hasSigningVars()) {
            register("release") {
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
                storeFile = file(providers.environmentVariable("SIGNING_STORE_FILE").get())
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
            }
        } else {
            logger.warn("Warning: No signing config found. Build will be unsigned.")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists() || hasSigningVars()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    flavorDimensions.add("variants")
    // Rosenweg: foss = APK fuer Rosenweg /apps (mit Rosenweg Updater), gplay = AAB fuer Google Play
    // (ohne Updater; src/gplay/AndroidManifest.xml nimmt Play-heikle Rechte heraus). Gebaut von
    // Rosenweg/Website android-release.yml mit play: true (:app:bundleGplayRelease).
    productFlavors {
        register("foss") { buildConfigField("boolean", "ROSENWEG_PLAY", "false") }
        register("gplay") { buildConfigField("boolean", "ROSENWEG_PLAY", "true") }
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
        // UpdaterBruecke: foss ruft den Rosenweg Updater, gplay tut nichts
        getByName("foss").java.directories.add("src/foss/kotlin")
        getByName("gplay").java.directories.add("src/gplay/kotlin")
    }

    compileOptions {
        val currentJavaVersionFromLibs =
            JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    dependenciesInfo {
        includeInApk = false
    }

    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
    }

    // Rosenweg: nur die applicationId ist eigen (ch.rosenweg4303.clock); Kotlin-Namensraum wie im Original.
    namespace = "org.fossify.clock"

    lint {
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        lintConfig = rootProject.file("lint.xml")
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

detekt {
    baseline = file("detekt-baseline.xml")
    config.setFrom("$rootDir/detekt.yml")
    buildUponDefaultConfig = true
    allRules = false
}

// Rosenweg Play-Fassung (Flavor gplay): kein Rosenweg Updater, Apps aus Google Play duerfen sich nicht
// selbst installieren (REQUEST_INSTALL_PACKAGES). cloud bringt ihn transitiv mit und ruft ihn seit
// 0.15.2 nur per Name auf (ohne ihn fehlt dort "Nach Updates suchen").
configurations.configureEach {
    if (name.startsWith("gplay")) exclude(group = "ch.rosenweg4303", module = "updater")
}

dependencies {
    // Rosenweg Updater (ohne Geraet: alle Rosenweg-Apps aus dem Katalog der Anlage aktuell halten)
    "fossImplementation"("ch.rosenweg4303:updater:0.2.1") // nur foss, siehe oben
    // Rosenweg-Anmeldung (Anmeldeschirm: Karte, Rosenweg-Konto, QR) und Weg zur Haupt-API; die Uhr
    // gleicht Wecker, Weltuhren und Timer mit dem Rosenweg-Backend ab (rosenweg/UhrAbgleich.kt)
    implementation("ch.rosenweg4303:cloud:0.19.0")
    // Zustellung: kann FCM nicht zustellen, eigene Verbindung zum Rosenweg-Broker (rosenweg/UhrZustellung.kt)
    implementation("ch.rosenweg4303:zustellung:0.2.0")
    implementation(libs.fossify.commons)
    implementation(libs.androidx.work.runtime.ktx)
    // Push: andere Geraete der Person und neue App-Versionen melden sich sofort (rosenweg/UhrPush.kt)
    implementation(libs.firebase.messaging)

    implementation(libs.bundles.lifecycle)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.preference)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.numberpicker)
    implementation(libs.autofittextview)
    implementation(libs.eventbus)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    detektPlugins(libs.compose.detekt)
}

// detekt 1.23.x kennt als --jvm-target hoechstens 22 und laeuft nicht auf JDK 25 (CI: detekt-Job mit
// JDK 21). Betrifft nur die Analyse, nicht den erzeugten Bytecode (Java 25).
tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach { jvmTarget = "22" }
tasks.withType<io.gitlab.arturbosch.detekt.DetektCreateBaselineTask>().configureEach { jvmTarget = "22" }
