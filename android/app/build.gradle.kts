// Gimbo Home: schlanker Startbildschirm (Launcher) für Android-Handys.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // Screenshots für die README (nur Unit-Tests, nicht in der APK)
    id("app.cash.paparazzi")
}

android {
    namespace = "dev.hiarni.gimbo.home"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.hiarni.gimbo.home"
        minSdk = 26
        targetSdk = 35
        versionName = "1.0.0"
        // Aus der Version berechnet (1.2.3 -> 10203): Android installiert nur höhere Nummern
        versionCode = versionName!!.split('.').map(String::toInt).let { (a, b, c) -> a * 10000 + b * 100 + c }
    }

    // Signatur wie in der Gimbo-Familie: Schlüssel nicht im Repo (lokal ~/.gradle/gradle.properties, bei GitHub als Secret).
    // Ohne Schlüssel baut Gradle mit dem Debug-Schlüssel.
    val gimboKey = providers.gradleProperty("gimboStoreFile").orNull
    signingConfigs {
        if (gimboKey != null) create("gimbo") {
            storeFile = file(gimboKey)
            storePassword = providers.gradleProperty("gimboStorePassword").get()
            keyAlias = "gimbo"
            keyPassword = storePassword
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.findByName("gimbo") ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("gimbo") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        fatal += setOf("NewApi", "InlinedApi")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Changelog in die App, damit jede Version offline lesbar bleibt (auf GitHub bleibt nur das neueste Release)
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/changelog"))
}

val changelog = tasks.register<Copy>("changelog") {
    from(rootDir.resolve("../CHANGELOG.md")) { rename { "changelog.de.md" } }
    from(rootDir.resolve("../CHANGELOG.en.md")) { rename { "changelog.en.md" } }
    into(layout.buildDirectory.dir("generated/changelog"))
}
tasks.named("preBuild") { dependsOn(changelog) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Eingebaute Symbole (nur die benutzten bleiben nach dem Schrumpfen im APK)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // org.json gibt es auf dem Handy, in Unit-Tests nur als Attrappe
}

// Unit-Tests nur für Debug
androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enableUnitTest = false }
}
// Das Zusammensetzen der README-Bilder braucht java.awt aus dem JDK, das Android sonst beim Kompilieren ausblendet
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (name.endsWith("UnitTestKotlin")) compilerOptions.noJdk.set(false)
}
tasks.withType<Test>().configureEach {
    file("src/test/snapshots").mkdirs()
    systemProperty("gimbo.docs", rootProject.layout.projectDirectory.dir("../docs").asFile.path)
    jvmArgs("-Dfile.encoding=UTF-8")
    outputs.upToDateWhen { false }
    testLogging { events("failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
