import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.library)
}

abstract class GenerateFeatureGates : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val catalog: RegularFileProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun generate() {
        val gates = JsonSlurper().parse(catalog.get().asFile) as Map<*, *>
        require(gates.size in 1..64)
        val entries = gates.entries.joinToString(",\n    ") { (id, definition) ->
            val gate = definition as? Map<*, *>
            val name = gate?.get("name")
            val fallback = gate?.get("fallback")
            require(id is String && id.matches(Regex("f[1-9][0-9]{0,8}")) && name is String &&
                name.matches(Regex("[A-Z][a-zA-Z0-9]{0,47}")) && fallback is Boolean) {
                "Every feature gate needs a stable ID, a name and a boolean fallback."
            }
            "$name(\"$id\", $fallback)"
        }
        val file = output.file("org/mobilism/material/data/FeatureGate.java").get().asFile
        file.parentFile.mkdirs()
        file.writeText("""
            package org.mobilism.material.data;
            public enum FeatureGate {
                ${entries};
                public final String wireKey;
                public final boolean fallback;
                FeatureGate(String wireKey, boolean fallback) { this.wireKey = wireKey; this.fallback = fallback; }
            }
        """.trimIndent())
    }
}

androidComponents.onVariants { variant ->
    val generate = tasks.register<GenerateFeatureGates>("generate${variant.name.replaceFirstChar { it.uppercase() }}FeatureGates") {
        catalog.set(rootProject.layout.projectDirectory.file("services/daily-usage/lib/feature-catalog.json"))
    }
    variant.sources.java?.addGeneratedSourceDirectory(generate, GenerateFeatureGates::output)
}

android {
    namespace = "org.mobilism.material.data"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.jsoup)
    implementation(libs.androidx.core)
    api(libs.coroutines.android)
    implementation(libs.okhttp)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
