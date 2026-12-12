plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

// Both platform adapters consume the JVM artifact. The domain implementation lives in commonMain.
kotlin {
    sourceSets.commonMain.dependencies { api("org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0") }
    jvm {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
