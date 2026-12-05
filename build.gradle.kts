plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint) apply false
}

repositories {
    mavenCentral()
}

subprojects {
    repositories {
        mavenCentral()
        google()
    }

    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "dev.detekt")

    val buildDirPath = layout.buildDirectory.asFile.get().toPath()
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        version.set("1.8.0")
        filter {
            exclude { element ->
                element.file.toPath().startsWith(buildDirPath)
            }
        }
    }

    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig = true
        allRules = false
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        source.setFrom(
            fileTree(projectDir) {
                include("src/main/kotlin/**/*.kt")
            },
        )
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }
}
