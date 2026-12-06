plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
    alias(libs.plugins.spotless)
}

allprojects {
    group = "com.taskhub"
    version = "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
    }
}

spotless {
    kotlinGradle {
        target("*.gradle.kts", "*/*.gradle.kts")
        ktlint()
    }
}

subprojects {
    apply(plugin = "com.diffplug.spotless")

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(25)
            }
        }

        tasks.withType<JavaCompile>().configureEach {
            options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all", "-Werror"))
        }

        configure<com.diffplug.gradle.spotless.SpotlessExtension> {
            java {
                target("src/*/java/**/*.java")
                palantirJavaFormat(
                    rootProject.extensions
                        .getByType<VersionCatalogsExtension>()
                        .named("libs")
                        .findVersion("palantir-java-format")
                        .get()
                        .requiredVersion,
                )
                removeUnusedImports()
                trimTrailingWhitespace()
                endWithNewline()
            }
        }
    }
}
