plugins {
    java
    id("org.springframework.boot")
}

tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir(rootProject.projectDir)
}

val migrationJar = tasks.register<Jar>("migrationJar") {
    archiveClassifier.set("migrations")
    from(sourceSets.main.get().output)
    include("db/migration/**")
}

// 다른 모듈의 테스트가 H2에 같은 마이그레이션을 적용할 수 있게 마이그레이션만 담은 JAR을 내보낸다.
val migrations by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}
artifacts { add(migrations.name, migrationJar) }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
}
