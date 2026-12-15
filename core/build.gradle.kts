// Pure Kotlin/JVM module: growth history maths, refill detection, forecasts, duplicate grouping,
// picture fingerprints, sharpness, rules, safety scores and safe-bin bookkeeping.
// No Android dependencies, so all of it is unit-tested on a plain JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.junit)
}
