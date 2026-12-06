plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
}

val officialNexusEndpoint = "https://mcp.nexusdock.co"
val defaultDevNexusEndpoint = "http://10.0.2.2:8080"
val devNexusEndpoint = providers.gradleProperty("agentdock.devEndpoint")
    .orElse(defaultDevNexusEndpoint)
    .get()

val releaseKeystorePath = providers.environmentVariable("ANDROID_RELEASE_KEYSTORE").orNull
val releaseKeystorePassword = providers.environmentVariable("ANDROID_RELEASE_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANDROID_RELEASE_KEY_ALIAS").orNull
val releaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}

if (releaseTaskRequested) {
    require(!releaseKeystorePath.isNullOrBlank()) {
        "ANDROID_RELEASE_KEYSTORE is required for release builds"
    }
    require(!releaseKeystorePassword.isNullOrBlank()) {
        "ANDROID_RELEASE_KEYSTORE_PASSWORD is required for release builds"
    }
    require(!releaseKeyAlias.isNullOrBlank()) {
        "ANDROID_RELEASE_KEY_ALIAS is required for release builds"
    }
}

fun String.asBuildConfigString(): String =
    buildString {
        append('"')
        append(this@asBuildConfigString.replace("\\", "\\\\").replace("\"", "\\\""))
        append('"')
    }

android {
    namespace = "com.uvwt.agentdock"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.uvwt.agentdock"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            releaseKeystorePath?.let { storeFile = file(it) }
            storePassword = releaseKeystorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeystorePassword
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "NEXUS_ENDPOINT", devNexusEndpoint.asBuildConfigString())
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        release {
            buildConfigField("String", "NEXUS_ENDPOINT", officialNexusEndpoint.asBuildConfigString())
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// Android Build Tools 35 的 Windows AIDL 输出会把反斜杠命令行写入 Java 注释。
// 包路径包含以 u 开头的片段时，javac 会把它误识别为 Unicode 转义。
// 仅移除生成文件中的 invocation 注释，不改变接口内容；待 AGP 支持
// AIDL --omit_invocation 后可以删除此兼容处理。
if (System.getProperty("os.name").startsWith("Windows")) {
    tasks.withType<com.android.build.gradle.tasks.AidlCompile>().configureEach {
        doLast {
            val invocationHeader = Regex("""(?m)^ \* Using: [^\r\n]*\r?\n""")
            sourceOutputDir.get().asFile.walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach { generatedFile ->
                    val original = generatedFile.readText()
                    val sanitized = invocationHeader.replaceFirst(original, "")
                    if (sanitized != original) {
                        generatedFile.writeText(sanitized)
                    }
                }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
