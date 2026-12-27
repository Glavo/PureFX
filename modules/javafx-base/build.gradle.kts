import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

val upstream = providers.gradleProperty("purefx.upstream.version").get()
val revision = providers.gradleProperty("purefx.revision").get()
val timestamp = providers.gradleProperty("purefx.upstream.timestamp").get()
val buildStamp = timestamp.replace(":", "") + "-pure.$revision"
val runtimeVersion = "$upstream-internal+0-$buildStamp"

val generateVersionInfo = tasks.register<Sync>("generateVersionInfo") {
    val tokens = mapOf(
        "BUILD_TIMESTAMP" to buildStamp,
        "HUDSON_JOB_NAME" to "not_hudson",
        "HUDSON_BUILD_NUMBER" to "0",
        "RELEASE_SUFFIX" to "-internal",
        "RELEASE_VERSION_SHORT" to upstream,
        "RELEASE_VERSION_LONG" to runtimeVersion
    )
    inputs.properties(tokens)
    from("src/main/version-info") {
        into("com/sun/javafx/runtime")
        filter<ReplaceTokens>("tokens" to tokens)
    }
    filteringCharset = "UTF-8"
    into(layout.buildDirectory.dir("generated/sources/version-info/java"))
}

sourceSets.main {
    java.srcDir(generateVersionInfo)
}

val generateJavaFXProperties = tasks.register<WriteProperties>("generateJavaFXProperties") {
    destinationFile.set(layout.buildDirectory.file("module-lib/javafx.properties"))
    property("javafx.version", upstream)
    property("javafx.runtime.version", runtimeVersion)
}

tasks.test {
    inputs.files(generateJavaFXProperties)
}
