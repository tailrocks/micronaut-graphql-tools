import java.time.Duration

plugins {
    `kotlin-dsl`
}

// Maven Central first, as in the root settings.gradle.kts (#1657)
repositories {
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation("io.micronaut.build.internal:micronaut-gradle-plugins:8.2.9")
    implementation("com.diffplug.spotless:spotless-plugin-gradle:8.12.0")
}

dependencies {
    testImplementation(platform(libs.micronaut.platform))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val testTimeoutSeconds = providers.gradleProperty("testTimeoutSeconds").orElse("300")

tasks.test {
    useJUnitPlatform()
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    timeout = Duration.ofMinutes(55)
    systemProperty("junit.jupiter.execution.timeout.default", "${testTimeoutSeconds.get()}s")
}
