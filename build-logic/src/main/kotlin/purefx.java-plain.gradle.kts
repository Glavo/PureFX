import purefx.PureFXJavaOptions

plugins {
    `java-library`
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

val useReleaseFlag = extensions.create<PureFXJavaOptions>("purefxJava").useReleaseFlag.convention(true)

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.headerOutputDirectory.unsetConvention().unset()
    options.release.set(useReleaseFlag.filter { it }.map { 25 })
}

tasks.withType<Jar>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

tasks.test {
    useJUnitPlatform()
    systemProperty("junit.jupiter.execution.timeout.test.method.default", "120s")
    systemProperty("junit.jupiter.execution.timeout.lifecycle.method.default", "20s")
}
