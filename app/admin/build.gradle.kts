plugins {
    java
    id("org.springframework.boot")
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir(rootProject.projectDir)
}

dependencies {
    implementation(project(":context:account"))
    implementation(project(":shared:web"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation(project(":context:catalog"))
    runtimeOnly("org.postgresql:postgresql")
    implementation("org.springframework:spring-tx")
}
