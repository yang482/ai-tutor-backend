plugins { java }

evaluationDependsOn(":app:learning")
evaluationDependsOn(":app:admin")
evaluationDependsOn(":app:db-migration")

val learningJar = project(":app:learning").tasks.named<Jar>("bootJar").flatMap { it.archiveFile }
val adminJar = project(":app:admin").tasks.named<Jar>("bootJar").flatMap { it.archiveFile }
val dbMigrationJar = project(":app:db-migration").tasks.named<Jar>("bootJar").flatMap { it.archiveFile }
// 관리자 앱은 학습 앱과 같은 진입점 패키지를 써서 테스트 클래스패스에 넣지 않고, 경계 검사용 클래스 디렉터리만 넘긴다.
val adminClasses = project(":app:admin").extensions.getByType<SourceSetContainer>()["main"].output.classesDirs

tasks.test {
    workingDir(rootProject.projectDir)
    inputs.files(learningJar, adminJar, dbMigrationJar, adminClasses)
    systemProperty("aitutor.test.learning-jar", learningJar.get().asFile.absolutePath)
    systemProperty("aitutor.test.admin-jar", adminJar.get().asFile.absolutePath)
    systemProperty("aitutor.test.db-migration-jar", dbMigrationJar.get().asFile.absolutePath)
    systemProperty("aitutor.test.admin-classes", adminClasses.asPath)
}

dependencies {
    // 경계 검사가 학습 앱과 그 영역·어댑터 모듈의 클래스를 읽는다.
    testRuntimeOnly(project(":app:learning"))
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
    testImplementation("com.h2database:h2")
}
