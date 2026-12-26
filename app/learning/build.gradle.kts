plugins {
    java
    id("org.springframework.boot")
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir(rootProject.projectDir)
}

tasks.test {
    workingDir(rootProject.projectDir)
}

sourceSets.test {
    // HEIC 업로드 테스트는 이미지 어댑터의 방향 테스트 픽스처를 함께 사용한다.
    resources.srcDir(rootProject.file("adapter/image/src/test/resources"))
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.apache.tomcat.embed:tomcat-embed-websocket")
    implementation("org.springframework:spring-tx")
    implementation(project(":context:account"))
    implementation(project(":context:catalog"))
    implementation(project(":context:learning"))
    implementation(project(":shared:web"))
    runtimeOnly(project(":adapter:ai"))
    runtimeOnly(project(":adapter:image"))
    runtimeOnly(project(":adapter:storage"))
    runtimeOnly("org.postgresql:postgresql")
    testImplementation(project(":adapter:ai"))
    testImplementation(project(":adapter:image"))
    testImplementation(platform("org.springframework.ai:spring-ai-bom:2.1.1"))
    testImplementation("org.springframework.ai:spring-ai-starter-model-openai")
    testImplementation("com.h2database:h2")
    testImplementation("org.flywaydb:flyway-core")
    testRuntimeOnly(project(":app:db-migration", "migrations"))
}
