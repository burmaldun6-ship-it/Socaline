import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

fun extractStringNames(file: File): Set<String> {
    if (!file.exists()) return emptySet()
    val regex = Regex("""<string\s+name="([^"]+)"""")
    return regex.findAll(file.readText()).map { it.groupValues[1] }.toSet()
}

val localeRegistryDir = layout.buildDirectory.dir("generated/source/localeRegistry/com/socaline/app/core/locale")

val generateLocaleRegistry by tasks.registering {
    val resDir = file("src/main/res")
    val outputDir = localeRegistryDir
    inputs.dir(resDir)
    outputs.dir(outputDir)
    doLast {
        val defaultKeys = extractStringNames(File(resDir, "values/strings.xml"))
        val tags = mutableListOf<String>()
        val valuesDirs = (resDir.listFiles { it -> it.isDirectory && it.name.startsWith("values-") }
            ?: emptyArray<File>()).sortedBy { it.name }
        for (dir in valuesDirs) {
            val code = dir.name.removePrefix("values-")
            if (code.contains("-")) continue
            val stringsFile = File(dir, "strings.xml")
            if (!stringsFile.exists()) continue
            if (extractStringNames(stringsFile) == defaultKeys) tags.add(code)
        }
        val outputFile = File(outputDir.get().asFile, "LocaleRegistry.kt")
        outputFile.parentFile.mkdirs()
        val tagsLiteral = tags.joinToString(", ") { "\"$it\"" }
        outputFile.writeText(
            "package com.socaline.app.core.locale\n\n" +
                "object LocaleRegistry {\n" +
                "    val tags: List<String> = listOf($tagsLiteral)\n" +
                "}\n"
        )
    }
}

tasks.matching { it.name.startsWith("compile") && it.name.contains("Kotlin") }
    .configureEach { dependsOn(generateLocaleRegistry) }
tasks.named("preBuild") { dependsOn(generateLocaleRegistry) }

android {
    namespace = "com.socaline.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.socaline.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    sourceSets {
        getByName("main") {
            java.srcDir(localeRegistryDir)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            // android.util.Log и другие android-стабы в JVM-тестах — no-op вместо исключений.
            isReturnDefaultValues = true
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            keepDebugSymbols.add("**/libandroidx.graphics.path.so")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.session)

    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.turbine)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
