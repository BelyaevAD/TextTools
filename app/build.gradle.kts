import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.ExecOperations
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":platform"))
    implementation(compose.desktop.currentOs)
    implementation(libs.material3)
    implementation(compose.components.resources)
    implementation(libs.coroutines)
    implementation(libs.sqldelight.driver)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sentry)
    testImplementation(libs.kotlin.test)
}

kotlin {
    jvmToolchain(21)
}

compose.desktop {
    application {
        mainClass = "dev.belyaevad.texttools.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "TextTools"
            packageVersion = "1.1.8"
            description = "TextTools"
            vendor = "BelyaevAD"
            modules("java.sql", "java.net.http", "java.management", "jdk.unsupported")
            windows {
                iconFile.set(project.file("packaging/icon.ico"))
                menuGroup = "TextTools"
                perUserInstall = true
                shortcut = true
                menu = true
            }
            linux {
                iconFile.set(project.file("packaging/icon.png"))
                packageName = "texttools"
            }
        }
    }
}

interface ExecOpsService {
    @get:Inject
    val execOperations: ExecOperations
}

val execOps = objects.newInstance<ExecOpsService>().execOperations

tasks.register("prepareLightShim") {
    val outDir = layout.buildDirectory.dir("wix-shim")
    val source = rootProject.layout.projectDirectory.file("packaging/windows/LightShim.cs")
    val script = rootProject.layout.projectDirectory.file("packaging/windows/light-multilang.ps1")
    inputs.file(source)
    inputs.file(script)
    outputs.dir(outDir)
    mustRunAfter("clean")
    doLast {
        val dir = outDir.get().asFile
        dir.mkdirs()
        val csc = File(System.getenv("WINDIR"), "Microsoft.NET/Framework64/v4.0.30319/csc.exe")
        execOps.exec {
            commandLine(csc.absolutePath, "/nologo", "/out:${dir.resolve("light.exe")}", source.asFile.absolutePath)
        }
        script.asFile.copyTo(dir.resolve("light-multilang.ps1"), overwrite = true)
    }
}

tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
    if (targetFormat != TargetFormat.Msi) return@configureEach
    // light.exe in the WiX directory is replaced in doFirst. WiX 3 cannot link every
    // culture in one invocation (LGHT0100); the shim builds one MSI per culture.
    dependsOn("prepareLightShim")
    val windowsPackaging = rootProject.layout.projectDirectory.dir("packaging/windows")
    inputs.dir(windowsPackaging).withPropertyName("windowsPackaging").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(layout.buildDirectory.dir("wix-shim")).withPropertyName("wixShim").withPathSensitivity(PathSensitivity.RELATIVE)
    val wixResourcesDir = layout.buildDirectory.dir("wix-resources")
    // Compose 1.13 runs packageMsi with --app-image, so AbstractJPackageTask omits --resource-dir.
    // Pass a clean resource directory containing main.wxs and l10n-*.wxl directly to jpackage.
    freeArgs.addAll(
        "--resource-dir",
        wixResourcesDir.get().asFile.absolutePath,
        "--win-shortcut-prompt",
        "--license-file",
        rootProject.file("LICENSE").absolutePath,
        "--about-url",
        "https://github.com/BelyaevAD/TextTools",
        "--win-help-url",
        "https://github.com/BelyaevAD/TextTools",
        "--win-update-url",
        "https://github.com/BelyaevAD/TextTools/releases",
    )
    doFirst {
        val wixDir = wixToolsetDir.get().asFile
        val realLight = wixDir.resolve("light-wix.exe")
        val light = wixDir.resolve("light.exe")
        if (!realLight.isFile) light.copyTo(realLight)
        val config = wixDir.resolve("light.exe.config")
        val realConfig = wixDir.resolve("light-wix.exe.config")
        if (config.isFile) {
            if (!realConfig.isFile) config.copyTo(realConfig)
            config.delete()
        }
        val shimDir =
            layout.buildDirectory
                .dir("wix-shim")
                .get()
                .asFile
        shimDir
            .resolve("light.exe")
            .copyTo(light, overwrite = true)
        shimDir
            .resolve("light-multilang.ps1")
            .copyTo(wixDir.resolve("light-multilang.ps1"), overwrite = true)
        val sourceDir = windowsPackaging.asFile
        val destDir = wixResourcesDir.get().asFile
        destDir.deleteRecursively()
        destDir.mkdirs()
        sourceDir
            .listFiles()
            ?.filter { it.isFile && (it.name == "main.wxs" || it.extension.equals("wxl", true)) }
            ?.forEach { file -> file.copyTo(destDir.resolve(file.name), overwrite = true) }
        check(destDir.resolve("main.wxs").isFile) { "main.wxs was not copied to $destDir" }
    }
    doLast {
        // check-msi.ps1 proves the MSI really has the JpKeepUser* actions from main.wxs.
        val msi =
            destinationDir
                .get()
                .asFile
                .walkTopDown()
                .filter { it.isFile && it.extension.equals("msi", true) }
                .maxByOrNull { it.lastModified() }
        checkNotNull(msi) { "packageMsi produced no .msi under ${destinationDir.get().asFile}" }
        execOps.exec {
            commandLine(
                "powershell.exe",
                "-NoLogo",
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-File",
                windowsPackaging.file("check-msi.ps1").asFile.absolutePath,
                msi.absolutePath,
            )
        }
    }
}
