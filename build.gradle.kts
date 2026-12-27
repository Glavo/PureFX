plugins {
    base
    id("org.glavo.gradle-wrapper-neo") version "0.4.0"
}

val upstream = providers.gradleProperty("purefx.upstream.version").get()
val revision = providers.gradleProperty("purefx.revision").get()

val release = providers.gradleProperty("purefx.release").orNull == "true"
val jitpack = providers.environmentVariable("JITPACK").orNull == "true"

allprojects {
    if (jitpack) {
        group = providers.environmentVariable("GROUP").get() + "." + providers.environmentVariable("ARTIFACT").get()
        version = providers.environmentVariable("VERSION").get()
    } else {
        group = "org.glavo.purefx"
        version = "$upstream-pure.$revision" + if (release) "" else "-SNAPSHOT"
    }
}

val assembleSDK = tasks.register<Zip>("assembleSDK") {
    group = "build"
    archiveBaseName.set("purefx-sdk")
    into("legal") {
        from("LICENSE", "ADDITIONAL_LICENSE_INFO", "ASSEMBLY_EXCEPTION")
    }
}

val assembleJMODs = tasks.register<Zip>("assembleJMODs") {
    group = "build"
    archiveBaseName.set("purefx-jmods")
}

tasks.check {
    dependsOn(":purefx-arch-checks:test")
}

val centralBundle = tasks.register<Zip>("centralBundle") {
    group = "publishing"
    archiveBaseName.set("purefx-central")
    val release = providers.gradleProperty("purefx.release").orNull == "true"
    val signed = providers.gradleProperty("purefx.sign").orNull == "true"
    from(layout.buildDirectory.dir("staging")) {
        include("org/glavo/purefx/*/${project.version}/*")
        exclude("**/maven-metadata*")
    }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    doFirst {
        require(release && signed) { "Central bundles require -Ppurefx.release=true -Ppurefx.sign=true" }
    }
}

subprojects {
    val module = name.replace('-', '.')
    val legal = layout.projectDirectory.dir("src/main/legal")
    if (projectDir.parentFile.name == "modules") {
        val modulePath = path
        centralBundle.configure { dependsOn("$modulePath:publishPurefxPublicationToStagingRepository") }
        pluginManager.withPlugin("java") {
            val jar = tasks.named<Jar>("jar")
            assembleSDK.configure {
                from(jar) { into("lib") }
                from(legal) { into("legal/$module") }
            }
        }
    }
    pluginManager.withPlugin("purefx.java-module") {
        val jmod = tasks.named("createJMOD")
        assembleJMODs.configure { from(jmod) }
    }
}
