import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnLockMismatchReport
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink

plugins {
    base
    //trick: for the same plugin versions in all sub-modules
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.compose.hot.reload) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose.compiler) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.devtool.ksp) apply false
    alias(libs.plugins.gms.google.services) apply false
}

println("🚀 Debug: Root Project Version is [${rootProject.version}]")

tasks.register("setBuildVersion") {
    group = "versioning"
    description = "Updates the version and build number in gradle.properties and iosApp Config.xcconfig"

    val pNewVersion = project.providers.gradleProperty("newVersion").orElse("")
    val pBuildNumber = project.providers.gradleProperty("buildNumber").orElse("")

    val gradlePropertiesFile = layout.projectDirectory.file("gradle.properties")
    val xcconfigFile = layout.projectDirectory.file("sampleApp/iosApp/Configuration/Config.xcconfig")

    doLast {
        val newVersion = pNewVersion.get()
        val newBuildNumber = pBuildNumber.get()
        val taskLogger = this.logger

        if (newVersion.isBlank() && newBuildNumber.isBlank()) {
            return@doLast
        }

        // Update gradle.properties
        val propertiesFile = gradlePropertiesFile.asFile
        if (propertiesFile.exists()) {
            val lines = propertiesFile.readLines()
            val newLines = lines.map { line ->
                val trimmedLine = line.trim()
                when {
                    newVersion.isNotBlank() && trimmedLine.startsWith("version=") -> "version=$newVersion"
                    newBuildNumber.isNotBlank() && trimmedLine.startsWith("buildNumber=") -> "buildNumber=$newBuildNumber"
                    else -> line
                }
            }
            propertiesFile.writeText(newLines.joinToString("\n"))
            taskLogger.lifecycle("Updated gradle.properties -> version: $newVersion, code: $newBuildNumber")
        }

        // Update sampleApp/iosApp/Configuration/Config.xcconfig
        val xcFile = xcconfigFile.asFile
        if (xcFile.exists()) {
            val lines = xcFile.readLines()
            val newLines = lines.map { line ->
                val trimmedLine = line.trim()
                when {
                    newVersion.isNotBlank() && trimmedLine.startsWith("MARKETING_VERSION=") -> "MARKETING_VERSION=$newVersion"
                    newBuildNumber.isNotBlank() && trimmedLine.startsWith("CURRENT_PROJECT_VERSION=") -> "CURRENT_PROJECT_VERSION=$newBuildNumber"
                    else -> line
                }
            }
            xcFile.writeText(newLines.joinToString("\n"))
            taskLogger.lifecycle("Updated Config.xcconfig -> MARKETING_VERSION: $newVersion, CURRENT_PROJECT_VERSION: $newBuildNumber")
        } else {
            taskLogger.warn("Warning: sampleApp/iosApp/Configuration/Config.xcconfig not found!")
        }
    }
}

subprojects {
    group = "io.lackstudio.omnifeed"
    version = rootProject.version
    afterEvaluate {
        println("   👉 Subproject [${name}] version: $version")

        val pSkipLint = providers.gradleProperty("skip.lint").orNull?.toBoolean() == true
        val pSkipTests = providers.gradleProperty("skip.tests").orNull?.toBoolean() == true
        val pSkipNativeTests = providers.gradleProperty("skip.native.tests").orNull?.toBoolean() == true

        if (pSkipLint) {
            tasks.matching { it.name.contains(Regex("lint", RegexOption.IGNORE_CASE)) }.configureEach {
                enabled = false
            }
        }

        if (pSkipTests) {
            tasks.withType<Test>().configureEach {
                enabled = false
            }
        }

        if (pSkipNativeTests) {
            tasks.withType<KotlinNativeTest>().configureEach {
                enabled = false
            }
            tasks.withType<KotlinNativeLink>().configureEach {
                enabled = false
            }
        }
    }

    // Ensure that all JS & WasmJs test tasks across every subproject module
    // explicitly depend on all NPM install and Wasm tooling setup tasks completing first.
    tasks.withType<KotlinJsTest>().configureEach {
        dependsOn(rootProject.tasks.matching {
            it.name.endsWith("NpmInstall") || it.name.endsWith("ToolingSetup")
        })
    }

    // Listen: Whenever a subproject applies the 'maven-publish' plugin, automatically inject POM settings for it
    plugins.withId("maven-publish") {

        // Configure publishing
        extensions.configure<PublishingExtension> {
            publications.withType<MavenPublication> {
                // Set Artifact ID
                // Prefer the setting from gradle.properties; if not present, use the project name (folder name)
                val explicitArtifactId = providers.gradleProperty("POM_ARTIFACT_ID").orNull
                if (explicitArtifactId != null) {
                    artifactId = explicitArtifactId
                }

                pom {
                    name.set(providers.gradleProperty("POM_NAME").orElse(project.name))
                    description.set(providers.gradleProperty("POM_DESCRIPTION").orElse(""))
                    // Configure shared information (same for all modules)
                    url.set("https://github.com/lackary/omnifeed-kmp")

                    licenses {
                        license {
                            name.set("The Apache License, Version 2.0")
                            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        }
                    }

                    developers {
                        developer {
                            id.set("lackary")
                            name.set("Henry Huang")
                            email.set("lackary@gmail.com")
                        }
                    }

//                    scm {
//                        connection.set("scm:git:git://github.com/lackary/omnifeed-kmp.git")
//                        developerConnection.set("scm:git:ssh://github.com/lackary/omnifeed-kmp.git")
//                        url.set("https://github.com/lackary/omnifeed-kmp")
//                    }

                    // Configure dynamic information (automatically fetched for each module)
                    // If the subproject does not have a description, use the project name instead
                    if (!description.isPresent) {
                        description.set("Library module: ${project.name}")
                    }
                }
            }
        }
    }
}

plugins.withType<YarnPlugin> {
    the<YarnRootExtension>().apply {
        yarnLockMismatchReportProperty.set(YarnLockMismatchReport.WARNING)
        yarnLockAutoReplaceProperty.set(true)
    }
}

// Workaround for KT-82693 / KT-92901: prevent concurrent Yarn invocations (--mutex network)
// from causing kotlinWasmNpmInstall to exit 0 silently without writing build/wasm/yarn.lock.
abstract class YarnMutexService : BuildService<BuildServiceParameters.None>

val yarnMutex = gradle.sharedServices.registerIfAbsent("yarnMutex", YarnMutexService::class.java) {
    maxParallelUsages.set(1)
}

tasks.matching {
    it.name in setOf(
        "kotlinNpmInstall",
        "kotlinWasmNpmInstall",
        "kotlinToolingSetup",
        "kotlinWasmToolingSetup"
    )
}.configureEach {
    usesService(yarnMutex)
}

tasks.named<Delete>("clean") {
    setDelete(emptySet<Any>())
    doFirst {
        val buildDir = project.projectDir.resolve("build")
        val symlink = project.projectDir.resolve("sampleApp/iosApp/KotlinMultiplatformLinkedPackage")
        project.providers.exec {
            commandLine("rm", "-rf", buildDir.absolutePath, symlink.absolutePath)
            isIgnoreExitValue = true
        }
    }
}

allprojects {
    tasks.matching { it.name == "cleanSwiftImportFingerprintArtifacts" }.configureEach {
        (this as? Delete)?.setDelete(emptySet<Any>())
        doFirst {
            val syntheticDir = project.rootProject.projectDir.resolve("build/kotlin")
            project.providers.exec {
                commandLine("rm", "-rf", syntheticDir.absolutePath)
                isIgnoreExitValue = true
            }
        }
    }
}
