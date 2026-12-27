plugins {
    `java-platform`
    id("purefx.publish")
}

dependencies {
    constraints {
        for (module in rootProject.subprojects.filter { it.projectDir.parentFile.name == "modules" && it != project }) {
            api(project(module.path))
        }
    }
}
