import purefx.configureCSSMetadataTest

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

val decora = sourceSets.create("decora") {
    java.srcDir("src/main/jsl-decora")
}
val prism = sourceSets.create("prism") {
    java.srcDir("src/main/jsl-prism")
}

dependencies {
    api(project(":javafx-base"))
    compileOnly(libs.jetbrains.annotations)
    add("testModules", libs.jetbrains.annotations)
    for (compiler in listOf(decora, prism)) {
        add(compiler.implementationConfigurationName, project(":purefx-jslc"))
        add(compiler.implementationConfigurationName, libs.antlr4)
    }
}

val shaderGenerators = listOf(decora, prism).map { compiler ->
    val name = compiler.name.replaceFirstChar { it.uppercase() }
    val sourceDir = file("src/main/jsl-${compiler.name}")
    val output = layout.buildDirectory.dir("generated/sources/jsl-${compiler.name}/java")
    tasks.register<JavaExec>("generate${name}Shaders") {
        inputs.dir(sourceDir)
        outputs.dir(output)
        javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
        classpath = compiler.runtimeClasspath
        args("-i", sourceDir, "-o", output.get().asFile, "-t", "-gpu")
        // The generators' timestamp checks cannot detect changed backend templates.
        doFirst {
            output.get().asFile.deleteRecursively()
            output.get().asFile.mkdirs()
        }
        if (compiler == decora) {
            mainClass.set("GenAllDecoraShaders")
            args("-pkg", "com/sun/scenario/effect")
        } else {
            mainClass.set("CompileJSL")
            args("-pkg", "com/sun/prism")
        }
    }
}

val gpuOutput = layout.buildDirectory.dir("generated/shaders")
val gpuShaders = tasks.register<JavaExec>("generateGPUShaders") {
    val output = gpuOutput.get().asFile
    inputs.files(shaderGenerators)
    outputs.dir(gpuOutput)
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    classpath = prism.runtimeClasspath
    mainClass.set("org.glavo.purefx.shader.ShaderCompiler")
    args(output)
    for (compiler in listOf(decora, prism)) {
        args(layout.buildDirectory.dir("generated/sources/jsl-${compiler.name}/java").get().asFile)
    }
    doFirst { output.deleteRecursively() }
}

// Decora renderers and generated peer factories refer to each other.
sourceSets.main {
    shaderGenerators.forEach { java.srcDir(it) }
    java.srcDir(gpuShaders.map { gpuOutput.get().dir("java") })
    resources.srcDir(gpuShaders.map { gpuOutput.get().dir("resources") })
}

configureCSSMetadataTest()
tasks.test {
    inputs.property("metalProfile", providers.environmentVariable("PUREFX_TEST_METAL").orElse(""))
    inputs.property("vkProfile", providers.environmentVariable("PUREFX_TEST_VK").orElse(""))
    inputs.property("dxProfile", providers.environmentVariable("PUREFX_TEST_D3D11").orElse(""))
    inputs.property("glShaderProfile", providers.environmentVariable("PUREFX_TEST_GL_PROFILE").orElse(""))
    inputs.property("gpuProfile", providers.environmentVariable("PUREFX_TEST_GL").orElse(""))
    inputs.property("sdlProfile", providers.environmentVariable("PUREFX_TEST_SDL").orElse(""))
    if (providers.environmentVariable("PUREFX_TEST_SDL").orNull == "1") {
        environment("SDL_VIDEO_DRIVER", "dummy")
    }
    jvmArgs("--enable-native-access=javafx.graphics,ALL-UNNAMED")
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}

tasks.jar {
    from("src/main/legal") { into("META-INF/legal") }
}
