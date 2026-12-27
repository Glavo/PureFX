package purefx

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.process.ExecOperations
import javax.inject.Inject

@CacheableTask
abstract class CompileCSSToBSS @Inject constructor(
    private val exec: ExecOperations,
    private val files: FileSystemOperations
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val skinDirectory: DirectoryProperty

    @get:Classpath
    abstract val compilerClasspath: ConfigurableFileCollection

    @get:Nested
    abstract val javaLauncher: Property<JavaLauncher>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun compile() {
        files.delete { delete(outputDirectory) }
        val root = skinDirectory.get().asFile
        val output = outputDirectory.get().asFile
        for (css in root.walkTopDown().filter { it.isFile && it.extension == "css" }) {
            val bss = output.resolve(css.relativeTo(root).path.removeSuffix(".css") + ".bss")
            bss.parentFile.mkdirs()
            exec.javaexec {
                executable = javaLauncher.get().executablePath.asFile.absolutePath
                // Always load Css2Bin from this build, even on JDKs that bundle JavaFX.
                jvmArgs("--limit-modules=java.se,jdk.jfr")
                classpath(compilerClasspath)
                mainClass.set("com.sun.javafx.css.parser.Css2Bin")
                args(css, bss)
            }
        }
    }
}

fun Project.configureCSSMetadataTest() {
    // Upstream tests scan a single directory containing both production and shim classes.
    val sources = extensions.getByType<SourceSetContainer>()
    val shims = layout.buildDirectory.dir("css-metadata/shims")
    val prepare = tasks.register<Sync>("prepareCSSMetadataTest") {
        from(sources.getByName("main").output.classesDirs, sources.getByName("shims").output.classesDirs)
        include("javafx/**/*.class")
        into(shims)
    }
    tasks.named<Test>("test") {
        dependsOn(prepare)
        systemProperty("CSS_META_DATA_TEST_DIR", shims.get().dir("javafx").asFile)
    }
}
