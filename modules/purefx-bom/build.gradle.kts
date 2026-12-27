plugins {
    `java-platform`
}

dependencies {
    constraints {
        for (module in rootProject.subprojects.filter { it.projectDir.parentFile.name == "modules" && it != project }) {
            api(project(module.path))
        }
    }
}
