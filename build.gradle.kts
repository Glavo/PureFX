plugins {
    base
    id("org.glavo.gradle-wrapper-neo") version "0.4.0"
}

val upstream = providers.gradleProperty("purefx.upstream.version").get()
val revision = providers.gradleProperty("purefx.revision").get()

allprojects {
    group = "org.glavo.purefx"
    version = "$upstream-pure.$revision-SNAPSHOT"
}

val assembleSdk = tasks.register<Zip>("assembleSdk") {
    group = "build"
    archiveBaseName.set("purefx-sdk")
    into("legal") {
        from("LICENSE", "ADDITIONAL_LICENSE_INFO", "ASSEMBLY_EXCEPTION")
    }
}

val assembleJmods = tasks.register<Zip>("assembleJmods") {
    group = "build"
    archiveBaseName.set("purefx-jmods")
}

tasks.check {
    dependsOn(":purefx-arch-checks:test")
}

subprojects {
    val module = name.replace('-', '.')
    val legal = layout.projectDirectory.dir("src/main/legal")
    if (projectDir.parentFile.name == "modules") {
        pluginManager.withPlugin("java") {
            val jar = tasks.named<Jar>("jar")
            assembleSdk.configure {
                from(jar) { into("lib") }
                from(legal) { into("legal/$module") }
            }
        }
    }
    pluginManager.withPlugin("purefx.java-module") {
        val jmod = tasks.named("createJmod")
        assembleJmods.configure { from(jmod) }
    }
}
