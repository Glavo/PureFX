plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

// jdk.unsupported.desktop is hidden by --release.
purefxJava.useReleaseFlag.set(false)

tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = "25"
    targetCompatibility = "25"
    options.compilerArgs.add("-Xlint:-options")
}

dependencies {
    implementation(project(":javafx-base"))
    api(project(":javafx-graphics"))
}
