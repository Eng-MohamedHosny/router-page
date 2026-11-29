plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.github.engmohamedhosny.routerpage"
    compileSdk = 36

    lint {
        // English-only for now (owner rule); values-ar holds a few early strings only.
        disable += "MissingTranslation"
    }

    defaultConfig {
        // Provisional: the owner may still change it before the first release.
        applicationId = "io.github.engmohamedhosny.routerpage"
        minSdk = 24
        targetSdk = 36
        // versionCode follows versionName: major * 10000 + minor * 100 + patch (docs/mobile/updater-notes.md)
        versionName = "0.1.0"
        versionCode = versionCodeOf(versionName!!)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The public repo whose releases the update notifier reads (docs/mobile/updater-notes.md).
        buildConfigField("String", "UPDATE_REPO", "\"Eng-MohamedHosny/router-page\"")
    }

    signingConfigs {
        // A shared debug key in the repo, so every machine builds APKs that install over each other.
        // It is the public Android debug key format (password "android"); not a release key.
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // The release key is the owner's and never lives in the repo: its path and passwords come from
    // ~/.gradle/gradle.properties (rpReleaseStoreFile, rpReleaseStorePassword, rpReleaseKeyAlias,
    // rpReleaseKeyPassword). Without them a release build is signed with the debug key and must not be
    // published (tools/release-android.mjs refuses it).
    val releaseStore = providers.gradleProperty("rpReleaseStoreFile").orNull
    if (releaseStore != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseStore)
            storePassword = providers.gradleProperty("rpReleaseStorePassword").get()
            keyAlias = providers.gradleProperty("rpReleaseKeyAlias").get()
            keyPassword = providers.gradleProperty("rpReleaseKeyPassword").get()
        }
    }

    buildTypes {
        release {
            // R8 full mode is the AGP default.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            // The four Bouncy Castle jars carry the same licence file: keep one copy.
            pickFirsts += "META-INF/LICENSE.md"
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                // Bouncy Castle data files for code R8 removes (post-quantum tables, cert path messages).
                "org/bouncycastle/pqc/**",
                "org/bouncycastle/pkix/CertPathReviewerMessages*.properties",
                "org/bouncycastle/x509/CertPathReviewerMessages*.properties",
            )
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.testLogging {
                events("failed", "skipped")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
            // M2 Roborazzi screenshot tests: verify snapshots by default; pass
            // -Droborazzi.test.record=true to record/update snapshots.
            val record = System.getProperty("roborazzi.test.record")
            if (record != null) {
                it.systemProperty("roborazzi.test.record", record)
            } else {
                it.systemProperty("roborazzi.test.verify", "true")
            }
            it.systemProperty("roborazzi.output.dir", file("src/test/snapshots").absolutePath)
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.webkit)
    implementation(libs.coroutines.android)
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    implementation(libs.bouncycastle.tls)

    testImplementation(libs.junit)

    // --- M2 UI preview & screenshot testing (kept separated for clean merges) ---
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// The JVM mock routers live in the test source set and can also be run on the dev PC, where the
// emulator reaches them through 10.0.2.2:  ./gradlew mockRouter
afterEvaluate {
    val unitTest = tasks.named<Test>("testDebugUnitTest")
    // The mocks run from copies of the jars: a running JVM locks its jars on Windows, which would
    // otherwise break the next build.
    val libs = layout.buildDirectory.dir("mock-router/lib")
    val copyMockLibs = tasks.register("mockRouterLibs") {
        dependsOn("compileDebugUnitTestSources")
        val classpath = objects.fileCollection().from(unitTest.map { it.classpath })
        val target = libs
        val list = layout.buildDirectory.file("mock-router/classpath.txt")
        inputs.files(classpath)
        outputs.dir(target)
        outputs.file(list)
        doLast {
            val dir = target.get().asFile.apply { mkdirs() }
            val entries = classpath.files.filter { it.exists() && it.name != "R.jar" }.mapIndexed { index, file ->
                if (file.isDirectory) file else file.copyTo(dir.resolve("$index-${file.name}"), overwrite = true)
            }
            list.get().asFile.writeText(entries.joinToString(File.pathSeparator))
        }
    }
    tasks.register<JavaExec>("mockRouter") {
        group = "verification"
        description = "Runs the mock legacy routers on 127.0.0.1 until stopped."
        dependsOn(copyMockLibs)
        val list = layout.buildDirectory.file("mock-router/classpath.txt")
        mainClass.set("io.github.engmohamedhosny.routerpage.mock.MockMainKt")
        doFirst { classpath = files(list.get().asFile.readText().split(File.pathSeparator)) }
    }
}

/** "1.2.3" -> 10203. Pre-release suffixes are not used for published builds. */
fun versionCodeOf(name: String): Int {
    val (major, minor, patch) = name.substringBefore('-').split('.').map { it.toInt() }
    return major * 10000 + minor * 100 + patch
}
