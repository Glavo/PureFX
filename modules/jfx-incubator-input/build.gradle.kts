plugins {
    id("purefx.java-module")
}

dependencies {
    api(project(":javafx-base"))
    api(project(":javafx-graphics"))
    api(project(":javafx-controls"))
}

tasks.test {
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}
