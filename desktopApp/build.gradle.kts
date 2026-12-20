import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.test)
}

val appVersion = "0.3.0"

// ---------------------------------------------------------------------------
// Moteur natif pour le PC : compilé avec CMake (gcc pour Linux, MinGW pour la
// DLL Windows). Le dossier « appResources » suit la convention de Compose :
// common/ (kits fournis), linux-x64/, windows-x64/ (bibliothèque native).
// ---------------------------------------------------------------------------
val engineDir = rootProject.layout.projectDirectory.dir("engine")
val cmakeLinuxDir = layout.buildDirectory.dir("cmake/linux-x64")
val cmakeWindowsDir = layout.buildDirectory.dir("cmake/windows-x64")
val appResourcesDir = layout.buildDirectory.dir("appResources")

val buildEngineLinux by tasks.registering(Exec::class) {
    group = "native"
    description = "Compile libh2engine.so pour Linux x86_64"
    inputs.dir(engineDir.dir("src"))
    inputs.file(engineDir.file("CMakeLists.txt"))
    outputs.file(cmakeLinuxDir.map { it.file("libh2engine.so") })
    val out = cmakeLinuxDir.get().asFile.absolutePath
    commandLine(
        "sh", "-c",
        "cmake -S '${engineDir.asFile.absolutePath}' -B '$out' -G Ninja -DCMAKE_BUILD_TYPE=Release > '$out.log' 2>&1 " +
            "&& cmake --build '$out' >> '$out.log' 2>&1 || (cat '$out.log'; exit 1)",
    )
}

val buildEngineWindows by tasks.registering(Exec::class) {
    group = "native"
    description = "Compile h2engine.dll pour Windows x86_64 (MinGW-w64)"
    inputs.dir(engineDir.dir("src"))
    inputs.file(engineDir.file("CMakeLists.txt"))
    outputs.file(cmakeWindowsDir.map { it.file("h2engine.dll") })
    val out = cmakeWindowsDir.get().asFile.absolutePath
    val toolchain = engineDir.file("cmake/mingw-w64-x86_64.cmake").asFile.absolutePath
    commandLine(
        "sh", "-c",
        "cmake -S '${engineDir.asFile.absolutePath}' -B '$out' -G Ninja -DCMAKE_BUILD_TYPE=Release " +
            "-DCMAKE_TOOLCHAIN_FILE='$toolchain' > '$out.log' 2>&1 && cmake --build '$out' >> '$out.log' 2>&1 " +
            "|| (cat '$out.log'; exit 1)",
    )
}

val withWindows = providers.gradleProperty("h2.windows").map { it == "true" }.orElse(false)

val assembleAppResources by tasks.registering(Sync::class) {
    group = "native"
    into(appResourcesDir)
    from(rootProject.layout.projectDirectory.dir("resources/drumkits")) {
        into("common/drumkits")
    }
    from(buildEngineLinux) { into("linux-x64") }
    if (withWindows.get()) {
        from(buildEngineWindows) { into("windows-x64") }
    }
}

tasks.named("compileKotlin") { dependsOn(assembleAppResources) }

tasks.test {
    dependsOn(assembleAppResources)
    useJUnit()
    systemProperty("h2.resources", appResourcesDir.get().asFile.absolutePath)
    systemProperty("h2.repo", rootProject.layout.projectDirectory.asFile.absolutePath)
    systemProperty("h2.screenshots", providers.gradleProperty("h2.screenshots").getOrElse(""))
    outputs.upToDateWhen { !providers.gradleProperty("h2.screenshots").isPresent }
}

compose.desktop {
    application {
        mainClass = "org.hydrogenoid.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dsun.java2d.uiScale.enabled=true")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Msi, TargetFormat.AppImage)
            packageName = "Hydrogenoid"
            packageVersion = appVersion
            description = "Boîte à rythmes compatible Hydrogen"
            vendor = "Hydrogenoid"
            licenseFile.set(rootProject.file("LICENSE"))
            appResourcesRootDir.set(appResourcesDir)
            modules("java.desktop", "java.prefs", "jdk.unsupported")
            linux {
                packageName = "hydrogenoid"
                menuGroup = "AudioVideo;Audio;Midi"
                appCategory = "Audio"
            }
            windows {
                menuGroup = "Hydrogenoid"
                upgradeUuid = "6f1b0d7e-3c55-4d7a-9a1e-6b6c1d2f9a01"
            }
        }
    }
}

// Les tâches de Compose qui copient les ressources passent après les nôtres.
tasks.matching { it.name.startsWith("prepareAppResources") || it.name.startsWith("run") }.configureEach {
    dependsOn(assembleAppResources)
}
