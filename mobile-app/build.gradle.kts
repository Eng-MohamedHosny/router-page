buildscript {
    dependencies {
        // AGP 9 has built-in Kotlin; this raises it to the Kotlin release we pin.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}
