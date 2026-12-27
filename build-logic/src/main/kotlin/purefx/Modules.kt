package purefx

import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Nested
import org.gradle.process.CommandLineArgumentProvider

interface PurefxJavaOptions {
    val useReleaseFlag: Property<Boolean>
}

class ModulePatch(
    @get:Input val name: String,
    @get:Classpath val path: FileCollection
)

class ModuleArguments(
    @get:Classpath val modulePath: FileCollection,
    @get:Nested val patches: List<ModulePatch> = emptyList(),
    @get:Input val exports: List<String> = emptyList(),
    @get:Input val resolveAll: Boolean = true
) : CommandLineArgumentProvider {
    override fun asArguments() = buildList {
        add("--module-path")
        add(modulePath.asPath)
        if (resolveAll) add("--add-modules=" + if (patches.isEmpty()) "ALL-MODULE-PATH" else patches.joinToString(",") { it.name })
        for (patch in patches) {
            add("--patch-module")
            add("${patch.name}=${patch.path.asPath}")
        }
        addAll(exports)
    }
}
