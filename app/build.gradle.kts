import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    jvm("desktop")
    jvmToolchain(21)
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation("org.jetbrains.compose.ui:ui-test-junit4:1.9.1")
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "mx.duplicados.MainKt"
        nativeDistributions {
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "duplicados"
            packageVersion = "1.0.0"
            description = "Detector local de archivos duplicados"
            vendor = "Proyecto final"
            includeAllModules = true
            windows { menuGroup = "Duplicados"; shortcut = true }
            linux { menuGroup = "Utility"; debMaintainer = "proyecto@example.com" }
        }
    }
}

// Gradle Sync otherwise stages native resources with mode 0644 on Linux.
tasks.withType<Sync>().configureEach {
    if (name == "prepareAppResources") {
        eachFile {
            if (name == "duplicados-engine") permissions { unix("rwxr-xr-x") }
        }
    }
}

// jpackage can reset permissions while copying resources into the app image.
tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        if (System.getProperty("os.name").startsWith("Linux")) {
            val engine = layout.buildDirectory.file("compose/binaries/main/app/duplicados/lib/app/resources/duplicados-engine").get().asFile
            check(engine.isFile) { "No se incluyó el motor Rust en el paquete Linux" }
            check(engine.setExecutable(true, false) && engine.canExecute()) { "No se pudo marcar el motor Linux como ejecutable" }
        }
    }
}
